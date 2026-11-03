"""모델 묶음(ai/Fall/runs/<날짜-시각>_harnet_h3/) 불러오기.

- manifest.json 의 파일 해시를 확인하고 시드별 가중치를 모두 올린다. 점수는 시드 평균
- harnet 모델 정의는 ssl-wearables 저장소 로컬 사본에서 읽는다(torch.hub source="local").
  실행 중 GitHub 에 접속하지 않고, 학술용 라이선스 코드를 이 저장소에 복사하지 않기 위함
"""

from __future__ import annotations

import hashlib
import json
from pathlib import Path

import numpy as np
import torch

from .preprocess import InputSpec


class Bundle:
    def __init__(self, path: Path, harnet_repo: Path, device: str = "cpu"):
        self.path, self.device = path, device
        self.manifest = json.loads((path / "manifest.json").read_text())
        assert self.manifest["model"].startswith("harnet5"), f"harnet5 묶음만 지원: {self.manifest['model']}"
        inp = self.manifest["input"]
        self.spec = InputSpec(fs=float(inp["fs"]), win_s=float(inp["win_s"]), lowpass_hz=float(inp["lowpass_hz"]))
        # 폴더 이름은 마운트 위치에 따라 바뀌므로 manifest 생성 시각으로 버전을 정한다(예: harnet5-h3@20261103-1042)
        created = self.manifest["created"].replace("-", "").replace(":", "")
        self.version = f"harnet5-h3@{created[:8]}-{created[9:13]}"
        self.models = []
        for key, info in self.manifest["models"].items():
            f = path / info["file"]
            assert hashlib.sha256(f.read_bytes()).hexdigest() == info["sha256"], f"파일이 바뀜: {f.name}"
            m = torch.hub.load(str(harnet_repo), "harnet5", source="local", class_num=2, pretrained=False)
            m.load_state_dict(torch.load(f, map_location=device))
            self.models.append(m.to(device).eval())

    @torch.no_grad()
    def score(self, x: np.ndarray) -> np.ndarray:
        """x [B, n, 3] g → 점수 [B] (softmax 클래스 1, 시드 평균)."""
        xt = torch.as_tensor(x, device=self.device).transpose(1, 2)
        return torch.stack([torch.softmax(m(xt), 1)[:, 1] for m in self.models]).mean(0).cpu().numpy()
