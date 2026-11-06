# -*- coding: utf-8 -*-
"""221호 문 쪽 절반(13.5 x 7.5 m) 배치 검증: 앵커 A(0,0) B(13.2,0.3) C(6.75,7.2), 천장 2.52 m.
1) 노이즈 0 → 정확히 복원되는가  2) 가우스-뉴턴과 일치하는가  3) 노이즈 5/10 cm 오차  4) z 범위 검사
5) 앱 지도 변환(originUnit·metersPerUnit·yUp) 왕복  6) 앵커 일직선 여부
실행: python verify_half.py
"""
import math, random
from trilat2d import solve_xy, solve_z, slant, H

ANCHORS = [(0.0, 0.0), (13.2, 0.3), (6.75, 7.2)]
ROOM = (0.0, 0.0, 13.5, 7.5)
MPU, ORIGIN_U, YUP = 0.054, (190.0, 265.0), True     # map_ward.json (221호 폭 500단위 = 27 m)

def gauss_newton(anchors, d, x0, y0, z0=1.0, iters=30):
    x, y, z = x0, y0, z0
    for _ in range(iters):
        r = []; J = []
        for (ax, ay), di in zip(anchors, d):
            dx, dy, dz = x-ax, y-ay, z-H
            rho = math.sqrt(dx*dx+dy*dy+dz*dz)
            r.append(rho - di); J.append((dx/rho, dy/rho, dz/rho))
        # 3x3 정규방정식 (J^T J) delta = -J^T r
        A = [[sum(J[k][i]*J[k][j] for k in range(3)) for j in range(3)] for i in range(3)]
        b = [-sum(J[k][i]*r[k] for k in range(3)) for i in range(3)]
        # 가우스 소거
        for i in range(3):
            p = max(range(i,3), key=lambda k: abs(A[k][i]))
            A[i],A[p] = A[p],A[i]; b[i],b[p] = b[p],b[i]
            if abs(A[i][i]) < 1e-12: return None
            for k in range(i+1,3):
                f = A[k][i]/A[i][i]
                for j in range(i,3): A[k][j] -= f*A[i][j]
                b[k] -= f*b[i]
        dlt = [0,0,0]
        for i in (2,1,0):
            dlt[i] = (b[i] - sum(A[i][j]*dlt[j] for j in range(i+1,3)))/A[i][i]
        x += dlt[0]; y += dlt[1]; z += dlt[2]
        if max(abs(v) for v in dlt) < 1e-10: break
    return x, y, z

def to_units(xm, ym):   # FloorMap.fromMeters
    return ORIGIN_U[0] + xm/MPU, ORIGIN_U[1] - ym/MPU if YUP else ORIGIN_U[1] + ym/MPU
def to_meters(u, v):    # FloorMap.toMeters
    return (u-ORIGIN_U[0])*MPU, (ORIGIN_U[1]-v)*MPU if YUP else (v-ORIGIN_U[1])*MPU

rnd = random.Random(3)
pts = [(x, y) for x in [0.3, 2, 4, 6.75, 9, 11, 13.2] for y in [0.3, 2, 3.75, 5.5, 7.2]]
heights = [0.3, 0.8, 1.0, 1.3, 1.6]

# 6) 일직선 검사
(x1,y1),(x2,y2),(x3,y3) = ANCHORS
area = abs((x2-x1)*(y3-y1) - (x3-x1)*(y2-y1))/2
print(f"[6] 앵커 삼각형 넓이 {area:.2f} m² (1 m² 이상이면 OK)")

# 1) 노이즈 0
worst = 0.0; worst_gn = 0.0; zbad = 0
for (x, y) in pts:
    for z in heights:
        d = [slant(a, (x, y, z)) for a in ANCHORS]
        xs, ys, _ = solve_xy(ANCHORS, d)
        worst = max(worst, math.hypot(xs-x, ys-y))
        g = gauss_newton(ANCHORS, d, xs, ys)
        worst_gn = max(worst_gn, math.hypot(g[0]-x, g[1]-y))
        zs = solve_z(ANCHORS, d, xs, ys)
        if zs is None or not (-0.05 <= zs <= H+0.05): zbad += 1
print(f"[1] 노이즈 0: 선형식 최대 오차 {worst:.2e} m ({len(pts)*len(heights)}개 지점×높이)")
print(f"[2] 가우스-뉴턴 최대 오차 {worst_gn:.2e} m, 선형식과 일치")
print(f"[4] 복원된 z가 바닥~천장 범위를 벗어난 경우 {zbad}개")

# 3) 노이즈
for sigma in (0.05, 0.10):
    errs = []
    for (x, y) in pts:
        for _ in range(200):
            z = rnd.choice(heights)
            d = [slant(a, (x, y, z)) + rnd.gauss(0, sigma) for a in ANCHORS]
            r = solve_xy(ANCHORS, d)
            if r is None: continue
            errs.append(math.hypot(r[0]-x, r[1]-y))
    errs.sort()
    print(f"[3] 노이즈 σ={sigma*100:.0f} cm: 평균 {sum(errs)/len(errs)*100:.1f} cm, 90% {errs[int(0.9*len(errs))]*100:.1f} cm, 최대 {errs[-1]*100:.1f} cm")
    # 방 밖으로 나가는 비율
    out = 0; n = 0
    for (x, y) in pts:
        for _ in range(50):
            d = [slant(a, (x, y, 1.0)) + rnd.gauss(0, sigma) for a in ANCHORS]
            r = solve_xy(ANCHORS, d); n += 1
            if r and not (ROOM[0]-0.3 <= r[0] <= ROOM[2]+0.3 and ROOM[1]-0.3 <= r[1] <= ROOM[3]+0.3): out += 1
    print(f"    방 경계 +30 cm 밖으로 나간 추정 {out}/{n}")

# 5) 지도 변환 왕복
w = 0.0
for (x, y) in pts:
    u, v = to_units(x, y); xb, yb = to_meters(u, v)
    w = max(w, math.hypot(xb-x, yb-y))
print(f"[5] 지도 변환 왕복 최대 오차 {w:.2e} m")
for (x, y) in [(0,0),(13.5,0),(0,7.5),(13.5,7.5),(6.75,3.75)]:
    u, v = to_units(x, y)
    print(f"    m ({x:5.2f},{y:5.2f}) → 지도 단위 ({u:6.1f},{v:6.1f})")
print("    기대: (0,0)→(190,265), (13.5,0)→(440,265), (0,7.5)→(190,126.1). 지도의 221호 사각형은 x 190~440, y 126~265 로 그려야 함")
