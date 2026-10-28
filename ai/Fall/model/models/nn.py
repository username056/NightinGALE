"""1D CNN, causal TCN 과 공통 학습기. 입력은 3채널 [B, 3, 40] (GPU 에서 원시 3축으로부터 계산)."""

from __future__ import annotations

import copy

import numpy as np
import torch
from torch import nn

from ..features import EPS, GRAV_N
from ..splits import inner_val
from .augment import Augmenter, AugSpec


def channels_t(x: torch.Tensor) -> torch.Tensor:
    """features.channels 의 torch 판. [B, T, 3] → [B, 3, T]."""
    mag = x.norm(dim=2)
    g = x[:, :GRAV_N].mean(1)
    gn = g / (g.norm(dim=1, keepdim=True) + EPS)
    v = torch.einsum("btc,bc->bt", x, gn)
    h = (x - v[..., None] * gn[:, None, :]).norm(dim=2)
    return torch.stack([mag, v, h], 1)


class CNN1D(nn.Module):
    def __init__(self, c_in: int = 3):
        super().__init__()

        def block(i, o, k):
            return [nn.Conv1d(i, o, k, padding=k // 2), nn.BatchNorm1d(o), nn.ReLU()]

        self.body = nn.Sequential(*block(c_in, 32, 5), *block(32, 64, 5), nn.MaxPool1d(2), *block(64, 64, 3))
        self.head = nn.Sequential(nn.Dropout(0.3), nn.Linear(64, 1))
        self.blocks = [self.body[:3], self.body[3:7], self.body[7:]]   # 파인튜닝 동결 단위

    def forward(self, x):
        return self.head(self.body(x).mean(-1)).squeeze(-1)


class CausalConv(nn.Conv1d):
    def __init__(self, i, o, k, dilation):
        super().__init__(i, o, k, dilation=dilation)
        self.left = (k - 1) * dilation

    def forward(self, x):
        return super().forward(nn.functional.pad(x, (self.left, 0)))


class TCNBlock(nn.Module):
    def __init__(self, i, o, k, dilation, dropout):
        super().__init__()
        self.net = nn.Sequential(
            CausalConv(i, o, k, dilation), nn.ReLU(), nn.Dropout(dropout),
            CausalConv(o, o, k, dilation), nn.ReLU(), nn.Dropout(dropout),
        )
        self.down = nn.Conv1d(i, o, 1) if i != o else nn.Identity()

    def forward(self, x):
        return self.net(x) + self.down(x)


class TCN(nn.Module):
    def __init__(self, c_in: int = 3, ch: int = 32, k: int = 3, dilations=(1, 2, 4, 8), dropout: float = 0.2):
        super().__init__()
        self.blocks = nn.ModuleList(
            TCNBlock(c_in if j == 0 else ch, ch, k, d, dropout) for j, d in enumerate(dilations))
        self.head = nn.Linear(ch, 1)

    def forward(self, x):
        for b in self.blocks:
            x = b(x)
        return self.head(x[:, :, -1]).squeeze(-1)


ARCH = {"cnn": CNN1D, "tcn": TCN}


class NNModel:
    """fixed_epochs: 지정하면 조기 종료 없이 전체 데이터로 그 에폭만 학습(사전학습 저장용).
    None 이면 학습 피험자의 1/9 를 검증으로 떼어 조기 종료."""

    def __init__(self, arch: str, seed: int = 0, batch: int = 256, lr: float = 1e-3, max_epochs: int = 50,
                 patience: int = 8, augment: bool = True, fixed_epochs: int | None = None, device: str = "cuda"):
        self.arch, self.seed, self.batch, self.lr = arch, seed, batch, lr
        self.max_epochs, self.patience, self.augment, self.device = max_epochs, patience, augment, device
        self.fixed_epochs = fixed_epochs
        self.history: list[tuple[int, float, float]] = []

    def _prep(self, X):
        x = torch.as_tensor(X, device=self.device)
        return (channels_t(x) - self.mu) / self.sd

    def fit(self, X, y, subject):
        torch.manual_seed(self.seed)
        np.random.seed(self.seed)
        val = inner_val(subject) if self.fixed_epochs is None else np.zeros(len(y), bool)
        dev = self.device
        Xt = torch.as_tensor(X[~val], device=dev)
        yt = torch.as_tensor(y[~val], dtype=torch.float32, device=dev)
        c = channels_t(Xt)
        self.mu, self.sd = c.mean((0, 2), keepdim=True), c.std((0, 2), keepdim=True) + EPS
        if val.any():
            Xv = self._prep(X[val])
            yv = torch.as_tensor(y[val], dtype=torch.float32, device=dev)

        self.net = ARCH[self.arch]().to(dev)
        pos_weight = (yt == 0).sum() / (yt == 1).sum().clamp(min=1)
        loss_fn = nn.BCEWithLogitsLoss(pos_weight=pos_weight)
        opt = torch.optim.Adam(self.net.parameters(), lr=self.lr)
        aug = Augmenter(AugSpec(), device=dev) if self.augment else None
        gen = torch.Generator(device=dev).manual_seed(self.seed)

        best, best_state, wait = np.inf, None, 0
        for ep in range(self.fixed_epochs or self.max_epochs):
            self.net.train()
            perm = torch.randperm(len(yt), device=dev, generator=gen)
            tr_loss = 0.0
            for i in range(0, len(perm), self.batch):
                b = perm[i:i + self.batch]
                xb = Xt[b]
                if aug is not None:
                    xb = aug(xb)
                logit = self.net((channels_t(xb) - self.mu) / self.sd)
                loss = loss_fn(logit, yt[b])
                opt.zero_grad(set_to_none=True)
                loss.backward()
                opt.step()
                tr_loss += loss.item() * len(b)
            if self.fixed_epochs:
                self.history.append((ep, tr_loss / len(yt), np.nan))
                continue
            v_loss = loss_fn(self._logits(Xv), yv).item()
            self.history.append((ep, tr_loss / len(yt), v_loss))
            if v_loss < best - 1e-4:
                best, best_state, wait = v_loss, copy.deepcopy(self.net.state_dict()), 0
            else:
                wait += 1
                if wait >= self.patience:
                    break
        if self.fixed_epochs:
            self.best_epoch = self.fixed_epochs - 1
        else:
            self.net.load_state_dict(best_state)
            self.best_epoch = int(np.argmin([h[2] for h in self.history]))
        return self

    def save(self, path) -> None:
        torch.save({
            "arch": self.arch, "seed": self.seed, "state": self.net.state_dict(),
            "mu": self.mu.cpu(), "sd": self.sd.cpu(), "epochs": len(self.history),
            "config": {"batch": self.batch, "lr": self.lr, "augment": self.augment, "fixed_epochs": self.fixed_epochs},
        }, path)

    @classmethod
    def load(cls, path, device: str = "cuda") -> "NNModel":
        d = torch.load(path, map_location=device)
        m = cls(d["arch"], seed=d["seed"], device=device, **d["config"])
        m.net = ARCH[d["arch"]]().to(device)
        m.net.load_state_dict(d["state"])
        m.net.eval()
        m.mu, m.sd = d["mu"].to(device), d["sd"].to(device)
        return m

    @torch.no_grad()
    def _logits(self, xc: torch.Tensor, batch: int = 65536) -> torch.Tensor:
        self.net.eval()
        return torch.cat([self.net(xc[i:i + batch]) for i in range(0, len(xc), batch)])

    @torch.no_grad()
    def predict(self, X):
        return torch.sigmoid(self._logits(self._prep(X))).float().cpu().numpy()


def n_params(arch: str) -> int:
    return sum(p.numel() for p in ARCH[arch]().parameters())
