# -*- coding: utf-8 -*-
"""순간이동 필터 검증: 걷는 궤적에 노이즈(σ 10 cm) + 가끔 NLOS(거리 +40 cm)를 넣고
원본 / 점프 거부 / 점프 거부 + 이동 중앙값 의 오차를 비교한다. 실행: python jump_filter.py"""
import math, random
from trilat2d import solve_xy, slant

ANCHORS = [(0.0, 0.0), (13.2, 0.3), (6.75, 7.2)]
DT = 0.5                 # 측정 주기 s (초당 2회)
V_MAX = 2.0              # 사람 최대 속도 m/s
GATE = 0.6               # 등속 예측 위치에서 이만큼(m) 넘게 벗어나면 오류로 봄 (오차 σ 14 cm의 약 4배)
MAX_REJECT = 3           # 연속 거부 상한. 넘으면 새 값을 받아들임(진짜로 멀리 간 경우)
rnd = random.Random(11)

class JumpFilter:
    """현재 추정이 직전 유효 위치에서 V_MAX*dt 보다 멀면 오류로 보고 직전 값 유지.
    연속 MAX_REJECT번 거부되면 기준이 틀렸다고 보고 새 값으로 리셋."""
    def __init__(self):
        self.last = None; self.vel = (0.0, 0.0); self.rejects = 0
    def step(self, p, dt=DT):
        if p is None: return self.last, "none"
        if self.last is None: self.last = p; return p, "init"
        pred = (self.last[0] + self.vel[0]*dt, self.last[1] + self.vel[1]*dt)   # 등속 예측
        dev = math.hypot(p[0]-pred[0], p[1]-pred[1])
        if dev > GATE*(1+self.rejects):            # 거부가 쌓일수록 허용 반경을 넓힘
            self.rejects += 1
            if self.rejects > MAX_REJECT:
                self.last = p; self.vel = (0.0, 0.0); self.rejects = 0; return p, "reset"
            return pred, "reject"                  # 거부한 주기는 예측 위치를 내보냄
        v = ((p[0]-self.last[0])/dt, (p[1]-self.last[1])/dt)
        sp = math.hypot(*v)
        if sp > V_MAX: v = (v[0]*V_MAX/sp, v[1]*V_MAX/sp)
        self.vel = (0.5*self.vel[0] + 0.5*v[0], 0.5*self.vel[1] + 0.5*v[1])   # 속도는 부드럽게
        self.rejects = 0; self.last = p; return p, "ok"

class Kalman:
    """등속 모델 2D 칼만. 상태 (x, y, vx, vy). 측정 잡음 r, 과정 잡음 q."""
    def __init__(self, r=0.15, q=0.5):
        self.x = None; self.P = None; self.r2 = r*r; self.q = q
    def step(self, p, dt=DT):
        if p is None:
            if self.x is None: return None
            self._predict(dt); return (self.x[0], self.x[1])
        if self.x is None:
            self.x = [p[0], p[1], 0.0, 0.0]; self.P = [[1,0,0,0],[0,1,0,0],[0,0,1,0],[0,0,0,1]]; return p
        self._predict(dt)
        # 측정 갱신 (위치만 관측) - 2x2 블록 계산
        for i in (0, 1):
            S = self.P[i][i] + self.r2
            K = [self.P[k][i]/S for k in range(4)]
            innov = p[i] - self.x[i]
            for k in range(4): self.x[k] += K[k]*innov
            Pi = [row[:] for row in self.P]
            for a in range(4):
                for b in range(4): self.P[a][b] = Pi[a][b] - K[a]*Pi[i][b]
        return (self.x[0], self.x[1])
    def _predict(self, dt):
        x = self.x; x[0] += x[2]*dt; x[1] += x[3]*dt
        F = [[1,0,dt,0],[0,1,0,dt],[0,0,1,0],[0,0,0,1]]
        P = self.P
        FP = [[sum(F[a][k]*P[k][b] for k in range(4)) for b in range(4)] for a in range(4)]
        P2 = [[sum(FP[a][k]*F[b][k] for k in range(4)) for b in range(4)] for a in range(4)]
        qd = self.q*dt
        for a in range(4): P2[a][a] += qd*(dt if a < 2 else 1)
        self.P = P2

class Median:
    def __init__(self, n=5): self.n = n; self.buf = []
    def step(self, p):
        self.buf.append(p); self.buf = self.buf[-self.n:]
        xs = sorted(q[0] for q in self.buf); ys = sorted(q[1] for q in self.buf)
        return xs[len(xs)//2], ys[len(ys)//2]

def walk():
    """침상(1,1) → 문(0.5,0.5) 왕복과 복도 방향 직진을 섞은 2분 궤적, 0.8 m/s, 중간 정지 포함"""
    pts = [(1.0, 1.0), (12.0, 1.5), (12.0, 6.0), (2.0, 6.5), (1.0, 1.0)]
    out = []; v = 0.8
    for (x0,y0),(x1,y1) in zip(pts, pts[1:]):
        L = math.hypot(x1-x0, y1-y0); n = int(L/(v*DT))
        for i in range(n): out.append((x0+(x1-x0)*i/n, y0+(y1-y0)*i/n))
        out += [(x1,y1)]*10          # 5초 정지
    return out

truth = walk()
raw=[]; gated=[]; smooth=[]; kal=[]; gk=[]; stat={"reject":0,"reset":0,"ok":0,"init":0,"none":0}
jf = JumpFilter(); md = Median(3); kf = Kalman(); jf2 = JumpFilter(); kf2 = Kalman()
for (x,y) in truth:
    z = 1.0
    d = []
    for a in ANCHORS:
        di = slant(a, (x,y,z)) + rnd.gauss(0, 0.10)
        if rnd.random() < 0.08: di += 0.40            # 8%: 몸이 가려 거리 +40 cm
        d.append(di)
    p = solve_xy(ANCHORS, d); p = (p[0], p[1]) if p else None
    raw.append(p)
    g, s = jf.step(p); stat[s] += 1; gated.append(g)
    smooth.append(md.step(g) if g else None)
    kal.append(kf.step(p))
    g2, _ = jf2.step(p); gk.append(kf2.step(g2))

def report(name, est):
    e = sorted(math.hypot(p[0]-t[0], p[1]-t[1]) for p,t in zip(est, truth) if p)
    jumps = sum(1 for a,b in zip(est, est[1:]) if a and b and math.hypot(b[0]-a[0], b[1]-a[1]) > 0.6)
    print(f"{name:24s} 평균 {sum(e)/len(e)*100:5.1f} cm  90% {e[int(0.9*len(e))]*100:5.1f}  최대 {e[-1]*100:5.1f} cm  순간이동(한 주기 0.6 m 초과) {jumps}회")
print(f"궤적 {len(truth)}개 샘플({len(truth)*DT:.0f}초), 노이즈 σ 10 cm, 8% NLOS +40 cm")
report("원본", raw)
report("점프 거부", gated)
report("점프 거부 + 중앙값3", smooth)
report("칼만(등속)", kal)
report("점프 거부 + 칼만", gk)
print("필터 통계:", stat, "(reset = 연속 거부 상한을 넘어 새 값으로 리셋한 횟수)")
