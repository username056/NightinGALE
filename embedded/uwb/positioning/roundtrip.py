# -*- coding: utf-8 -*-
"""지도 픽셀 → 실제 m(원점 221호 왼쪽 아래, y 위) → 앵커 3개 사선 거리 → 계산식 → m → 지도 픽셀 왕복 검증"""
import math, random
from trilat2d import solve_xy, solve_z, slant, H
MPU = 0.04                       # map_ward.json metersPerUnit
ORIGIN_U = (190.0, 265.0)        # 221호 왼쪽 아래 꼭짓점 (지도 단위). 방 사각형 x=190,y=0,w=500,h=265
def unit_to_m(u, v):  return ((u-ORIGIN_U[0])*MPU, (ORIGIN_U[1]-v)*MPU)       # y 위로 +
def m_to_unit(x, y):  return (ORIGIN_U[0] + x/MPU, ORIGIN_U[1] - y/MPU)
def app_from_meters(x, y, origin=(0.0,0.0)): return (origin[0] + x/MPU, origin[1] + y/MPU)  # 현재 앱 FloorMap.fromMeters (y 아래로)

# 앵커: 221호 천장 모서리 근처 (지도 단위) → m
anchors_u = [(200,10), (680,10), (440,255)]
anchors = [unit_to_m(*a) for a in anchors_u]
print("앵커 (m):", [(round(x,2),round(y,2)) for x,y in anchors])

rnd = random.Random(5)
tests = [(220,20),(440,130),(670,250),(300,200),(600,60)] + [(rnd.uniform(195,685), rnd.uniform(5,260)) for _ in range(5)]
print(f"{'지도 픽셀(입력)':<18}{'m 좌표':<16}{'계산된 m':<16}{'복원 픽셀(올바른 변환)':<24}{'오차px':>7}  | {'현재 앱 변환이 찍는 픽셀':<22}{'틀림px':>7}")
worst = 0
for (u,v) in tests:
    x,y = unit_to_m(u,v); z = rnd.choice([0.3,0.8,1.3])
    d = [slant(a,(x,y,z)) for a in anchors]                 # 노이즈 0 사선 거리
    xs,ys,_ = solve_xy(anchors, d)
    uu,vv = m_to_unit(xs,ys); err = math.hypot(uu-u, vv-v); worst=max(worst,err)
    au,av = app_from_meters(xs,ys); aerr = math.hypot(au-u, av-v)
    print(f"({u:6.1f},{v:6.1f})      ({x:5.2f},{y:5.2f})    ({xs:5.2f},{ys:5.2f})    ({uu:6.1f},{vv:6.1f})          {err:6.3f}  | ({au:6.1f},{av:6.1f})        {aerr:6.1f}")
print(f"\n올바른 변환 왕복 최대 오차 {worst:.2e} px (= {worst*MPU*100:.2e} cm)")
print("현재 앱 변환(originUnit [0,0], y 아래로)은 원점·y축이 달라 전부 다른 자리에 찍힘 → 지도 JSON originUnit을 [190,265]로, y를 위로 뒤집어야 함")
