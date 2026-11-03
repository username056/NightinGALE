"""FD-02 POST /v1/score. 요청·응답 형식은 backend fall/scoring/ScoreRequest.java, WindowScore.java 와 같다.

환경 변수
- FALL_AI_BUNDLE: 모델 묶음 폴더(manifest.json 이 있는 곳). 필수
- FALL_AI_HARNET_REPO: ssl-wearables 저장소 로컬 사본(hubconf.py 가 있는 곳). 필수
- FALL_AI_THRESHOLD: 응답에 실어 보낼 임계값. 기본 0.5. 운영 값은 참가자를 늘려 다시 정한다
- FALL_AI_DEVICE: cpu(기본) 또는 cuda
- FALL_AI_THREADS: torch CPU 스레드 수. 기본 1
"""

from __future__ import annotations

import logging
import os
from pathlib import Path

import numpy as np
import torch
from fastapi import FastAPI, HTTPException
from pydantic import BaseModel, ConfigDict, Field

from .bundle import Bundle
from .preprocess import WindowTooShort, to_input

log = logging.getLogger("fall.serve")


class Sample(BaseModel):
    model_config = ConfigDict(populate_by_name=True)
    seq: int
    t_ms: int = Field(alias="tMs")
    ax: float
    ay: float
    az: float


class ScoreRequest(BaseModel):
    model_config = ConfigDict(populate_by_name=True)
    tag_id: str = Field(alias="tagId")
    boot_id: str = Field(alias="bootId")
    placement: str
    range_g: int = Field(alias="rangeG")
    samples: list[Sample] = Field(min_length=2)


class AccelQuality(BaseModel):
    missingRatio: float
    saturatedRatio: float


class WindowScore(BaseModel):
    modelVersion: str
    threshold: float
    score: float
    windowEndTMs: int
    evidence: list[str]
    accelQuality: AccelQuality


def create_app() -> FastAPI:
    torch.set_num_threads(int(os.environ.get("FALL_AI_THREADS", "1")))
    bundle = Bundle(Path(os.environ["FALL_AI_BUNDLE"]), Path(os.environ["FALL_AI_HARNET_REPO"]),
                    device=os.environ.get("FALL_AI_DEVICE", "cpu"))
    threshold = float(os.environ.get("FALL_AI_THRESHOLD", "0.5"))
    log.info("모델 %s, 임계값 %.4f, 입력 %.0fHz·%.1fs", bundle.version, threshold, bundle.spec.fs, bundle.spec.win_s)

    app = FastAPI(title="NightinGALE 낙상 AI", version=bundle.version)

    @app.get("/health")
    def health() -> dict:
        return {"status": "UP", "modelVersion": bundle.version, "threshold": threshold,
                "input": {"rawHz": 50, "windowS": bundle.spec.win_s, "modelHz": bundle.spec.fs}}

    @app.post("/v1/score", response_model=WindowScore)
    def score(req: ScoreRequest) -> WindowScore:
        s = req.samples
        try:
            x, t_end, missing, saturated = to_input(
                np.array([a.seq for a in s]), np.array([a.t_ms for a in s]),
                np.array([[a.ax, a.ay, a.az] for a in s]), req.range_g, bundle.spec)
        except WindowTooShort as e:
            raise HTTPException(status_code=422, detail=str(e)) from e
        return WindowScore(modelVersion=bundle.version, threshold=threshold, score=float(bundle.score(x[None])[0]),
                           windowEndTMs=t_end, evidence=[],
                           accelQuality=AccelQuality(missingRatio=missing, saturatedRatio=saturated))

    return app
