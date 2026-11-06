# -*- coding: utf-8 -*-
"""position_filter 검증. 실행: python test_position_filter.py (표준 라이브러리만 사용)"""
import math, random
from trilat2d import solve_xy, slant
from position_filter import PositionFilter

ANCHORS = [(0.0, 0.0), (13.2, 0.3), (6.75, 7.2)]
ROOM = (0.0, 0.0, 13.5, 7.5)
DT = 0.5


def walk():
    pts = [(1.0, 1.0), (12.0, 1.5), (12.0, 6.0), (2.0, 6.5), (1.0, 1.0)]
    out = []
    for (x0, y0), (x1, y1) in zip(pts, pts[1:]):
        n = int(math.hypot(x1 - x0, y1 - y0) / (0.8 * DT))
        out += [(x0 + (x1 - x0) * i / n, y0 + (y1 - y0) * i / n) for i in range(n)]
        out += [(x1, y1)] * 10
    return out


def stats(est, truth):
    e = sorted(math.hypot(p[0] - t[0], p[1] - t[1]) for p, t in zip(est, truth) if p)
    jumps = sum(1 for a, b in zip(est, est[1:]) if a and b and math.hypot(b[0] - a[0], b[1] - a[1]) > 0.6)
    return sum(e) / len(e), e[int(0.9 * len(e))], e[-1], jumps


def simulate(sigma, nlos_p, gross_p, seed=11):
    rnd = random.Random(seed)
    truth = walk()
    raw, filt = [], []
    f = PositionFilter(ROOM)
    for (x, y) in truth:
        d = []
        for a in ANCHORS:
            di = slant(a, (x, y, 1.0)) + rnd.gauss(0, sigma)
            if rnd.random() < nlos_p:
                di += 0.40
            d.append(di)
        p = solve_xy(ANCHORS, d)
        p = (p[0], p[1]) if p else None
        if p and rnd.random() < gross_p:
            p = (p[0] + rnd.choice([-1, 1]) * rnd.uniform(2, 4), p[1] + rnd.uniform(-2, 2))
        raw.append(p)
        o = f.update(p, DT)
        filt.append((o.x, o.y) if o else None)
    return truth, raw, filt


ok = True
for sigma, nlos, gross in [(0.05, 0.0, 0.0), (0.10, 0.08, 0.0), (0.10, 0.08, 0.03)]:
    truth, raw, filt = simulate(sigma, nlos, gross)
    r = stats(raw, truth)
    s = stats(filt, truth)
    print(f"σ {sigma*100:.0f} cm, NLOS {nlos*100:.0f} %, 큰 오류 {gross*100:.0f} % | 원본 평균 {r[0]*100:4.0f} 최대 {r[2]*100:4.0f} 점프 {r[3]:2d} | 필터 평균 {s[0]*100:4.0f} 최대 {s[2]*100:4.0f} 점프 {s[3]:2d}")
    if s[0] > r[0] * 1.1:
        ok = False; print("  !! 필터가 평균 오차를 10 % 이상 키움")
    if gross > 0 and s[2] > 1.0:
        ok = False; print("  !! 큰 오류가 1 m 넘게 남음")

# 정지 중 큰 오류 하나: 출력이 20 cm 이상 안 튀어야 함
f = PositionFilter(ROOM)
outs = [f.update(p, DT) for p in [(3.0, 2.0)] * 6 + [(7.5, 5.0)] + [(3.0, 2.0)] * 6]
mx = max(math.hypot(o.x - 3.0, o.y - 2.0) for o in outs)
print(f"정지 중 4.5 m 튄 값 1개 → 출력 최대 이탈 {mx*100:.0f} cm, 튄 샘플 상태 {outs[6].state}/{outs[6].note}")
if mx > 0.2: ok = False; print("  !! 튄 값이 출력에 새어 나옴")

# 진짜로 멀리 이동(순간이동이 아니라 측정 공백 뒤 재등장): 4번째부터 새 자리로 리셋되어야 함
f = PositionFilter(ROOM)
outs = [f.update(p, DT) for p in [(1.0, 1.0)] * 4 + [(9.0, 6.0)] * 6]
notes = [o.note for o in outs[4:]]
print("멀리 재등장:", notes)
if "reset" not in notes: ok = False; print("  !! 리셋이 안 됨")

# 측정 공백 → stale
f = PositionFilter(ROOM)
outs = [f.update(p, DT) for p in [(1.0, 1.0)] * 3 + [None] * 7]
print("측정 공백 3.5 s 뒤 상태:", outs[-1].state)
if outs[-1].state != "stale": ok = False
print("PASS" if ok else "FAIL")
