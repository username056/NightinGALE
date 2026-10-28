"""환자복 조건을 흉내 내는 증강. GPU 에서 원시 3축 배치 [B, T, 3] 에 적용한 뒤 3채널을 다시 계산한다.

창 전체를 같은 각도로 돌리는 회전은 3채널(크기·수직·수평)이 회전 불변이라 효과가 없다.
대신 창 안에서 각도가 서서히 바뀌는 회전(천이 접히거나 당겨짐)을 쓴다.
"""

from __future__ import annotations

import math
from dataclasses import dataclass

import torch

from preprocess.common import FS


@dataclass(frozen=True)
class AugSpec:
    p: float = 0.5                       # 각 증강을 적용할 확률
    drift_deg: float = 20.0              # 창 안 회전 변화 최대 각도
    scale: tuple[float, float] = (0.8, 1.2)
    lowpass_hz: tuple[float, ...] = (3.0, 4.0, 5.0, 6.0, 8.0)
    noise_g: tuple[float, float] = (0.02, 0.05)
    stretch: float = 0.10


def _axis_angle(axis: torch.Tensor, ang: torch.Tensor) -> torch.Tensor:
    """axis [B, 3] 단위벡터, ang [B, T] → 회전행렬 [B, T, 3, 3] (Rodrigues)."""
    x, y, z = (axis[:, i, None] for i in range(3))
    c, s = torch.cos(ang), torch.sin(ang)
    C = 1 - c
    return torch.stack([
        torch.stack([c + x * x * C, x * y * C - z * s, x * z * C + y * s], -1),
        torch.stack([y * x * C + z * s, c + y * y * C, y * z * C - x * s], -1),
        torch.stack([z * x * C - y * s, z * y * C + x * s, c + z * z * C], -1),
    ], -2)


def _fir_bank(cutoffs: tuple[float, ...], taps: int = 9, device=None) -> torch.Tensor:
    """창 함수(Hamming) 저역 통과 FIR [len(cutoffs), taps]. 직류 이득 1."""
    n = torch.arange(taps, device=device) - (taps - 1) / 2
    win = torch.hamming_window(taps, periodic=False, device=device)
    rows = []
    for fc in cutoffs:
        w = 2 * fc / FS
        h = w * torch.sinc(w * n) * win
        rows.append(h / h.sum())
    return torch.stack(rows)


class Augmenter:
    def __init__(self, spec: AugSpec = AugSpec(), device: str = "cuda"):
        self.spec, self.device = spec, device
        self.fir = _fir_bank(spec.lowpass_hz, device=device)

    def _mask(self, B: int) -> torch.Tensor:
        return torch.rand(B, device=self.device) < self.spec.p

    def __call__(self, x: torch.Tensor) -> torch.Tensor:
        B, T, _ = x.shape
        sp = self.spec

        # 시간 늘이기·줄이기: 창 끝을 고정하고 늘림. 창 앞쪽이 모자라면 첫 샘플로 채움
        m = self._mask(B)
        if m.any():
            r = 1 + (torch.rand(B, device=x.device) * 2 - 1) * sp.stretch
            r = torch.where(m, r, torch.ones_like(r))
            pos = (T - 1) - (T - 1 - torch.arange(T, device=x.device))[None] * r[:, None]
            pos = pos.clamp(0, T - 1)
            lo = pos.floor().long()
            hi = (lo + 1).clamp(max=T - 1)
            f = (pos - lo)[..., None]
            x = torch.gather(x, 1, lo[..., None].expand(-1, -1, 3)) * (1 - f) + \
                torch.gather(x, 1, hi[..., None].expand(-1, -1, 3)) * f

        # 창 안에서 서서히 바뀌는 회전
        m = self._mask(B)
        if m.any():
            axis = torch.nn.functional.normalize(torch.randn(B, 3, device=x.device), dim=1)
            total = (torch.rand(B, device=x.device) * 2 - 1) * math.radians(sp.drift_deg) * m
            ang = total[:, None] * torch.linspace(0, 1, T, device=x.device)[None]
            x = torch.einsum("btij,btj->bti", _axis_angle(axis, ang), x)

        # 크기 배율 (센서 감도 차이)
        m = self._mask(B)
        s = torch.empty(B, device=x.device).uniform_(*sp.scale)
        x = x * torch.where(m, s, torch.ones_like(s))[:, None, None]

        # 저역 통과 (천의 충격 완충). 가장자리는 끝값 반복으로 채움
        m = self._mask(B)
        if m.any():
            k = self.fir[torch.randint(len(self.fir), (int(m.sum()),), device=x.device)]
            xm = x[m].permute(0, 2, 1)                      # [b, 3, T]
            pad = k.shape[1] // 2
            xm = torch.nn.functional.pad(xm, (pad, pad), mode="replicate")
            b = xm.shape[0]
            w = k.repeat_interleave(3, 0)[:, None, :]       # [b*3, 1, taps]
            y = torch.nn.functional.conv1d(xm.reshape(1, b * 3, -1), w, groups=b * 3)
            x = x.clone()
            x[m] = y.reshape(b, 3, T).permute(0, 2, 1)

        # 잔진동 잡음
        m = self._mask(B)
        sd = torch.empty(B, device=x.device).uniform_(*sp.noise_g) * m
        x = x + torch.randn_like(x) * sd[:, None, None]
        return x
