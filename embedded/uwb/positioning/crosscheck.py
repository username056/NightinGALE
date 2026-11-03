# -*- coding: utf-8 -*-
"""독립 검증: 선형 차분해 vs 3차원 비선형 최소제곱(가우스-뉴턴) 이 같은 답을 내는가"""
import math, random
from trilat2d import solve_xy, solve_z, slant, H
anchors = [(0.3, 0.3), (7.7, 0.3), (4.0, 5.7)]

def gauss_newton(anchors, d, x0, y0, z0, h=H, it=50):
    x, y, z = x0, y0, z0
    for _ in range(it):
        J = []; r = []
        for (ax, ay), di in zip(anchors, d):
            dist = math.sqrt((x-ax)**2 + (y-ay)**2 + (z-h)**2)
            J.append([(x-ax)/dist, (y-ay)/dist, (z-h)/dist]); r.append(dist - di)
        # 3x3 정규방정식 풀기 (J^T J) dx = -J^T r
        A = [[sum(J[k][i]*J[k][j] for k in range(3)) for j in range(3)] for i in range(3)]
        b = [-sum(J[k][i]*r[k] for k in range(3)) for i in range(3)]
        # 가우스 소거
        M = [A[i] + [b[i]] for i in range(3)]
        for i in range(3):
            p = max(range(i,3), key=lambda k: abs(M[k][i])); M[i], M[p] = M[p], M[i]
            if abs(M[i][i]) < 1e-12: return None
            for k in range(3):
                if k != i:
                    f = M[k][i]/M[i][i]; M[k] = [M[k][j] - f*M[i][j] for j in range(4)]
        dx = [M[i][3]/M[i][i] for i in range(3)]
        x += dx[0]; y += dx[1]; z += dx[2]
        if max(map(abs, dx)) < 1e-12: break
    return x, y, z

rnd = random.Random(11); worst = 0
for _ in range(2000):
    t = (rnd.uniform(0.3, 7.7), rnd.uniform(0.3, 5.7), rnd.uniform(0.2, 1.8))
    d = [slant(a, t) + rnd.gauss(0, 0.05) for a in anchors]
    x, y, _ = solve_xy(anchors, d); z = solve_z(anchors, d, x, y)
    g = gauss_newton(anchors, d, 4.0, 3.0, 1.0)   # 방 가운데에서 출발
    if g is None: continue
    worst = max(worst, math.hypot(x-g[0], y-g[1]))
print(f"노이즈 5cm 2000점: 선형 차분해 vs 가우스-뉴턴 3D 해의 xy 차이 최대 {worst*100:.3f} cm")
