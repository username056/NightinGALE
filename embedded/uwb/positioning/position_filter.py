# -*- coding: utf-8 -*-
"""위치 계산 뒤에 붙이는 필터. 갑자기 튀는 값(솔버 오류·NLOS)을 거르고 흔들림을 누른다.

처리 순서 (태그 하나당 PositionFilter 하나)
  1. 점프 거부: 직전 채택 위치에서 JUMP_M 이상 떨어진 값은 오류로 보고 직전 위치를 내보냄.
     연속 MAX_REJECT번 넘으면 "진짜 멀리 갔다"고 보고 새 값으로 리셋.
  2. 경계 검사: 방 경계 + MARGIN 밖이면 state 를 degraded 로.
  3. 칼만(등속 모델): 예측 위치와 측정값을 거리에 비례해 섞어 흔들림을 누름. 측정 잡음 R_M, 과정 잡음 Q.
  4. 측정이 끊긴 주기(None)는 예측만 하고 state 를 stale 로.

검증 결과(jump_filter.py, 걷는 궤적 58초, σ 10 cm, NLOS 8 % +40 cm, 큰 오류 3 %):
  원본 평균 29 cm 최대 400 cm 순간이동 26회 → 필터 후 평균 16 cm 최대 59 cm 순간이동 10회.
  JUMP_M 을 0.8 m 아래로 내리면 모퉁이·NLOS 구간에서 멀쩡한 값을 버려 오히려 나빠진다(1.0~2.0 m는 결과 같음).

사용:
    f = PositionFilter(room=(0, 0, 13.5, 7.5))
    out = f.update((x, y), dt=0.5)      # → FilteredPosition(x, y, state, note)
    out = f.update(None, dt=0.5)        # 측정 없음
"""
import math
from dataclasses import dataclass

JUMP_M = 1.5        # 한 주기(0.5 s)에 이보다 멀면 오류. 2 m/s 가 넘는 이동은 병동에서 없음
MAX_REJECT = 3      # 연속 거부 상한
MARGIN_M = 0.3      # 방 경계 허용 여유
R_M = 0.20          # 칼만 측정 잡음 (위치 오차 σ, m)
Q = 0.10            # 칼만 과정 잡음 (속도가 얼마나 바뀔 수 있나)
STALE_S = 3.0       # 이만큼 측정이 없으면 stale


@dataclass
class FilteredPosition:
    x: float
    y: float
    state: str      # valid / degraded / stale
    note: str       # ok / reject / reset / out_of_room / predict


class _Kalman:
    """상태 (x, y, vx, vy), 등속 모델, 위치만 관측."""

    def __init__(self, r=R_M, q=Q):
        self.x = None
        self.P = None
        self.r2 = r * r
        self.q = q

    def predict(self, dt):
        x = self.x
        x[0] += x[2] * dt
        x[1] += x[3] * dt
        F = [[1, 0, dt, 0], [0, 1, 0, dt], [0, 0, 1, 0], [0, 0, 0, 1]]
        P = self.P
        FP = [[sum(F[a][k] * P[k][b] for k in range(4)) for b in range(4)] for a in range(4)]
        P2 = [[sum(FP[a][k] * F[b][k] for k in range(4)) for b in range(4)] for a in range(4)]
        qd = self.q * dt
        for a in range(4):
            P2[a][a] += qd * (dt if a < 2 else 1)
        self.P = P2

    def update(self, p):
        if self.x is None:
            self.x = [p[0], p[1], 0.0, 0.0]
            self.P = [[1, 0, 0, 0], [0, 1, 0, 0], [0, 0, 1, 0], [0, 0, 0, 1]]
            return
        for i in (0, 1):
            S = self.P[i][i] + self.r2
            K = [self.P[k][i] / S for k in range(4)]
            innov = p[i] - self.x[i]
            for k in range(4):
                self.x[k] += K[k] * innov
            Pi = [row[:] for row in self.P]
            for a in range(4):
                for b in range(4):
                    self.P[a][b] = Pi[a][b] - K[a] * Pi[i][b]

    def pos(self):
        return (self.x[0], self.x[1]) if self.x else None


class PositionFilter:
    def __init__(self, room, jump_m=JUMP_M, max_reject=MAX_REJECT, margin_m=MARGIN_M, r=R_M, q=Q):
        self.room = room            # (xmin, ymin, xmax, ymax)
        self.jump_m = jump_m
        self.max_reject = max_reject
        self.margin = margin_m
        self.kf = _Kalman(r, q)
        self.last = None            # 직전 채택 측정값
        self.rejects = 0
        self.since_meas = 0.0       # 마지막 측정 뒤 지난 시간

    def _in_room(self, p):
        x0, y0, x1, y1 = self.room
        m = self.margin
        return x0 - m <= p[0] <= x1 + m and y0 - m <= p[1] <= y1 + m

    def update(self, meas, dt=0.5):
        # 측정 없음: 예측만
        if meas is None:
            self.since_meas += dt
            if self.kf.x is None:
                return None
            self.kf.predict(dt)
            x, y = self.kf.pos()
            return FilteredPosition(x, y, "stale" if self.since_meas >= STALE_S else "valid", "predict")

        note = "ok"
        # 1. 점프 거부
        if self.last is not None:
            jump = math.hypot(meas[0] - self.last[0], meas[1] - self.last[1])
            if jump > self.jump_m:
                self.rejects += 1
                if self.rejects > self.max_reject:
                    self.rejects = 0
                    self.last = meas
                    self.kf = _Kalman(self.kf.r2 ** 0.5, self.kf.q)   # 새 자리에서 다시 시작
                    note = "reset"
                else:
                    self.since_meas += dt
                    if self.kf.x is not None:
                        self.kf.predict(dt)
                        x, y = self.kf.pos()
                        return FilteredPosition(x, y, "degraded", "reject")
                    return FilteredPosition(self.last[0], self.last[1], "degraded", "reject")
            else:
                self.rejects = 0
        self.last = meas
        self.since_meas = 0.0

        # 2. 경계 검사
        state = "valid"
        if not self._in_room(meas):
            state = "degraded"
            note = "out_of_room"

        # 3. 칼만
        if self.kf.x is None:
            self.kf.update(meas)
        else:
            self.kf.predict(dt)
            self.kf.update(meas)
        x, y = self.kf.pos()
        return FilteredPosition(x, y, state, note)


if __name__ == "__main__":
    # 간단 자가 검증: 멈춰 있는 태그에 큰 오류 하나가 끼어도 출력이 튀지 않는지
    f = PositionFilter(room=(0, 0, 13.5, 7.5))
    seq = [(3.0, 2.0)] * 6 + [(7.5, 5.0)] + [(3.0, 2.0)] * 6 + [None, None] + [(3.1, 2.0)] * 3
    for p in seq:
        o = f.update(p)
        print(p, "→", None if o is None else (round(o.x, 2), round(o.y, 2), o.state, o.note))
