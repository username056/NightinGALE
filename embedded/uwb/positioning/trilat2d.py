# -*- coding: utf-8 -*-
"""2D 위치 추정: 같은 높이(천장) 앵커 3개 + 3차원 사선 거리 → (x, y) 와 보조 z
검증: 참값으로 사선 거리를 만들고, 노이즈·바이어스를 섞어 풀어서 오차를 본다."""
import math, random, statistics as stt

H = 2.52  # 천장 높이(m) = 앵커 높이

def solve_xy(anchors, d):
    """anchors: [(x,y)]*3 (높이 공통), d: 사선 거리 3개.  반환 (x, y, det)"""
    (x1,y1),(x2,y2),(x3,y3) = anchors
    k = [a[0]**2 + a[1]**2 - di**2 for a, di in zip(anchors, d)]
    a11, a12, b1 = 2*(x2-x1), 2*(y2-y1), k[1]-k[0]
    a21, a22, b2 = 2*(x3-x1), 2*(y3-y1), k[2]-k[0]
    det = a11*a22 - a12*a21
    if abs(det) < 1e-9:
        return None  # 앵커 일직선
    x = (b1*a22 - a12*b2) / det
    y = (a11*b2 - b1*a21) / det
    return x, y, det

def solve_z(anchors, d, x, y, h=H):
    """보조: (h-z)^2 = d^2 - 수평거리^2 를 세 앵커 평균. 음수면 None(모순)"""
    vals = []
    for (ax, ay), di in zip(anchors, d):
        r2 = di*di - (x-ax)**2 - (y-ay)**2
        if r2 < 0: r2 = 0.0  # 노이즈로 약간 음수면 0으로
        vals.append(h - math.sqrt(r2))
    return sum(vals)/3

def slant(anchor, tag, h=H):
    ax, ay = anchor; tx, ty, tz = tag
    return math.sqrt((tx-ax)**2 + (ty-ay)**2 + (tz-h)**2)

def naive_xy(anchors, d, z_assumed, h=H):
    """비교용: 태그 높이를 가정하고 수평거리로 바꾼 뒤 같은 식으로 풀기"""
    dh = [math.sqrt(max(di*di - (h-z_assumed)**2, 0)) for di in d]
    r = solve_xy(anchors, dh)
    return r[:2] if r else None

def run(anchors, room, sigma, bias, n=3000, seed=1, label=""):
    rnd = random.Random(seed)
    errs = {}; zerr = {}; naive_errs = {}
    for name, tz in [("서 있음 1.3m", 1.3), ("앉음 0.8m", 0.8), ("누움 0.3m", 0.3), ("침대 0.6m", 0.6)]:
        e = []; ez = []; en = []
        for _ in range(n):
            tx = rnd.uniform(0.3, room[0]-0.3); ty = rnd.uniform(0.3, room[1]-0.3)
            d = [slant(a, (tx,ty,tz)) + bias + rnd.gauss(0, sigma) for a in anchors]
            r = solve_xy(anchors, d)
            if r is None: continue
            x, y, _ = r
            e.append(math.hypot(x-tx, y-ty))
            ez.append(abs(solve_z(anchors, d, x, y) - tz))
            nv = naive_xy(anchors, d, 1.2)
            en.append(math.hypot(nv[0]-tx, nv[1]-ty))
        errs[name] = e; zerr[name] = ez; naive_errs[name] = en
    print(f"\n== {label}  σ={sigma*100:.0f}cm 바이어스={bias*100:+.0f}cm ==")
    print(f"{'태그 높이':<12}{'xy 평균':>9}{'xy 95%':>9}{'xy 최대':>9} | {'z 평균':>8} | {'높이1.2m 가정시 xy평균':>20}")
    for k in errs:
        e = sorted(errs[k]); en = naive_errs[k]
        print(f"{k:<12}{stt.mean(e)*100:8.1f}cm{e[int(0.95*len(e))]*100:7.1f}cm{e[-1]*100:7.1f}cm | {stt.mean(zerr[k])*100:6.1f}cm | {stt.mean(en)*100:18.1f}cm")

if __name__ == "__main__":
    room = (8.0, 6.0)  # 221호 가정 (실측 전)
    anchors = [(0.3, 0.3), (7.7, 0.3), (4.0, 5.7)]  # 천장 모서리 넓은 삼각형

    # 1) 노이즈 0: 정확히 복원되는가
    rnd = random.Random(7); worst = 0
    for _ in range(10000):
        t = (rnd.uniform(0, 8), rnd.uniform(0, 6), rnd.uniform(0.0, 2.4))
        d = [slant(a, t) for a in anchors]
        x, y, _ = solve_xy(anchors, d)
        worst = max(worst, math.hypot(x-t[0], y-t[1]), abs(solve_z(anchors, d, x, y) - t[2]))
    print(f"노이즈 0, 태그 높이 0~2.4m 무작위 1만 점: 최대 오차 {worst:.2e} m  (x,y,z 모두)")

    # 2) 현실 노이즈
    run(anchors, room, 0.05, 0.0, label="넓은 삼각형 배치")
    run(anchors, room, 0.10, 0.0, label="넓은 삼각형 배치")
    run(anchors, room, 0.05, 0.20, label="보정 안 한 바이어스 +20cm")

    # 3) 앵커 높이 불일치 (한 개가 5cm 낮게 달림), 알고리즘은 같은 높이로 믿음
    print("\n== 앵커 하나가 5cm 낮게 달린 경우 (노이즈 0) ==")
    rnd = random.Random(3); e = []
    for _ in range(3000):
        t = (rnd.uniform(0.3, 7.7), rnd.uniform(0.3, 5.7), rnd.choice([0.3, 0.8, 1.3]))
        d = [slant(anchors[0], t, H-0.05), slant(anchors[1], t), slant(anchors[2], t)]
        x, y, _ = solve_xy(anchors, d); e.append(math.hypot(x-t[0], y-t[1]))
    print(f"xy 평균 {stt.mean(e)*100:.1f}cm, 최대 {max(e)*100:.1f}cm")

    # 4) 좁은 배치 (앵커가 방 가운데 1.5m 삼각형)
    run([(3.5, 2.5), (4.5, 2.5), (4.0, 3.4)], room, 0.05, 0.0, label="좁은 삼각형 배치(나쁜 예)")

    # 5) 일직선 앵커
    print("\n일직선 앵커:", solve_xy([(0,0),(4,0),(8,0)], [3,3,3]))

    # 6) 범위 검사: 이상치
    t = (3.0, 2.0, 1.0); d = [slant(a, t) for a in anchors]; d[1] += 1.5  # 한 거리가 1.5m 튐
    x, y, _ = solve_xy(anchors, d); z = solve_z(anchors, d, x, y)
    print(f"거리 하나 1.5m 튐 → xy ({x:.2f},{y:.2f}) 참값 (3.00,2.00), z={z:.2f}  → z 범위[0,{H}] 검사로 {'거름' if not (0 <= z <= H) else '못 거름(잔차 검사 필요)'}")
    res = [abs(math.sqrt((x-a[0])**2+(y-a[1])**2+(H-max(min(z,H),0))**2) - di) for a, di in zip(anchors, d)]
    print(f"   잔차(cm): {[round(r*100,1) for r in res]}")
