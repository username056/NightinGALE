"""시뮬레이션 그림(SVG). 표준 라이브러리만 사용한다.

    python -m uwb_sim.plot layouts/sim-layout-01.json docs/sim-layout-01-los.svg   # 가시선 도면
"""

from __future__ import annotations

import math
import sys
from html import escape
from typing import TYPE_CHECKING

from .geometry import walls_between
from .model import Layout, load_layout

if TYPE_CHECKING:
    from .simulate import SimResult

FONT = "Malgun Gothic, NanumGothic, sans-serif"
LOS_COLOR = "#1D9E75"
NLOS_COLOR = "#D85A30"
FAIL_COLOR = "#A32D2D"
TRUE_COLOR = "#888780"
PATH_COLOR = "#185FA5"
ANCHOR_COLOR = "#534AB7"
DROP_COLOR = "#444441"
OUTAGE_FILL = "#F1EFE8"
TEXT_COLOR = "#2C2C2A"
MUTED_COLOR = "#5F5E5A"
ZONE_FILLS = ("#E6F1FB", "#FFFFFF", "#FAEEDA", "#EAF3DE")
SCALE = 50  # px/m
LEFT, TOP = 60, 40


class _Plan:
    """도면 좌표(m) → SVG 좌표(px). y축은 위가 북쪽."""

    def __init__(self, layout: Layout, top: float):
        self.layout = layout
        self.x_min, self.y_min, self.x_max, self.y_max = layout.space.bounds
        self.top = top
        self.width = (self.x_max - self.x_min) * SCALE
        self.height = (self.y_max - self.y_min) * SCALE

    def x(self, x: float) -> float:
        return LEFT + SCALE * (x - self.x_min)

    def y(self, y: float) -> float:
        return self.top + SCALE * (self.y_max - y)

    def base(self) -> list[str]:
        out = []
        for i, z in enumerate(self.layout.space.zones):
            pts = " ".join(f"{self.x(x):.1f},{self.y(y):.1f}" for x, y in z.polygon)
            fill = ZONE_FILLS[i % len(ZONE_FILLS)]
            out.append(f'<polygon points="{pts}" fill="{fill}" stroke="#B4B2A9" stroke-width="1"/>')
            lx = min(x for x, _ in z.polygon) + 0.1
            ly = max(y for _, y in z.polygon) - 0.3
            out.append(_text(self.x(lx), self.y(ly), z.id, 12, MUTED_COLOR))
        return out

    def top_layer(self) -> list[str]:
        out = []
        for w in self.layout.space.walls:
            out.append(
                f'<line x1="{self.x(w.a[0]):.1f}" y1="{self.y(w.a[1]):.1f}" x2="{self.x(w.b[0]):.1f}" '
                f'y2="{self.y(w.b[1]):.1f}" stroke="{TEXT_COLOR}" stroke-width="5" stroke-linecap="square"/>'
            )
        for p in self.layout.points:
            out.append(f'<circle cx="{self.x(p.x):.1f}" cy="{self.y(p.y):.1f}" r="4" fill="#FFFFFF" stroke="#0F6E56" stroke-width="1.5"/>')
            out.append(_text(self.x(p.x) + 7, self.y(p.y) - 6, p.id, 11, TEXT_COLOR))
        for a in self.layout.anchors:
            out.append(f'<rect x="{self.x(a.x) - 7:.1f}" y="{self.y(a.y) - 7:.1f}" width="14" height="14" rx="2" fill="{ANCHOR_COLOR}"/>')
            out.append(_text(self.x(a.x) + 10, self.y(a.y) + 18, a.id, 14, ANCHOR_COLOR, bold=True))
        return out


def render_run_svg(layout: Layout, result: SimResult) -> str:
    """위: 도면과 정답 이동 경로. 아래: 앵커마다 정답 거리(선)와 측정값(점)."""
    plan = _Plan(layout, TOP)
    width = int(LEFT + plan.width + 80)
    chart_w, chart_h, gap = plan.width, 130, 50
    first_chart = TOP + plan.height + 70
    n = len(layout.anchors)
    height = int(first_chart + n * (chart_h + gap) + 60)

    out = [_svg_open(width, height), *plan.base()]
    path = " ".join(f"{plan.x(p.x):.1f},{plan.y(p.y):.1f}" for p in result.poses)
    out.append(f'<polyline points="{path}" fill="none" stroke="{PATH_COLOR}" stroke-width="2.5" stroke-linejoin="round"/>')
    out += plan.top_layer()
    start, end = result.poses[0], result.poses[-1]
    out.append(f'<circle cx="{plan.x(start.x):.1f}" cy="{plan.y(start.y):.1f}" r="6" fill="{PATH_COLOR}"/>')
    out.append(f'<rect x="{plan.x(end.x) - 6:.1f}" y="{plan.y(end.y) - 6:.1f}" width="12" height="12" fill="{PATH_COLOR}"/>')
    out.append(_text(LEFT, TOP - 14, f"{result.run_id} · 파란 선 = 정답 이동 경로(● 시작, ■ 끝)", 13, TEXT_COLOR))

    duration_s = max(result.meta["duration_ms"] / 1000, 1e-9)
    ok = [float(r["distance_m"]) for r in result.ranges if r["distance_m"] != ""]
    d_max = max(ok + [float(t["true_distance_m"]) for t in result.truth])
    d_step = 2 if d_max <= 12 else 5
    d_top = d_step * math.ceil(d_max / d_step)
    t_step = next(s for s in (5, 10, 20, 30, 60, 120, 300) if duration_s / s <= 10)

    for k, a in enumerate(layout.anchors):
        y0 = first_chart + k * (chart_h + gap)
        cx = lambda t_ms: LEFT + chart_w * (t_ms / 1000) / duration_s  # noqa: E731
        cy = lambda d: y0 + chart_h * (1 - d / d_top)  # noqa: E731
        out.append(_text(LEFT, y0 - 10, f"앵커 {a.id} ({a.board}) 거리 (m)", 13, TEXT_COLOR, bold=True))
        out.append(f'<rect x="{LEFT}" y="{y0}" width="{chart_w}" height="{chart_h}" fill="none" stroke="#D3D1C7"/>')
        for o in result.outages:
            if o.anchor_id == a.id:
                x0, x1 = cx(o.start_ms), cx(min(o.end_ms, result.meta["duration_ms"]))
                out.append(f'<rect x="{x0:.1f}" y="{y0}" width="{max(x1 - x0, 0):.1f}" height="{chart_h}" fill="{OUTAGE_FILL}"/>')
        for d in range(0, d_top + 1, d_step):
            out.append(f'<line x1="{LEFT}" y1="{cy(d):.1f}" x2="{LEFT + chart_w}" y2="{cy(d):.1f}" stroke="#F1EFE8"/>')
            out.append(_text(LEFT - 8, cy(d) + 4, str(d), 11, MUTED_COLOR, anchor="end"))
        for s in range(0, int(duration_s) + 1, t_step):
            out.append(_text(cx(s * 1000), y0 + chart_h + 15, f"{s}s", 11, MUTED_COLOR, anchor="middle"))

        tries = [t for t in result.truth if t["anchor_id"] == a.id]
        by_seq = {r["sequence"]: r for r in result.ranges if r["anchor_id"] == a.id}
        line = " ".join(f"{cx(t['t_ms']):.1f},{cy(float(t['true_distance_m'])):.1f}" for t in tries)
        out.append(f'<polyline points="{line}" fill="none" stroke="{TRUE_COLOR}" stroke-width="1.5"/>')
        for t in tries:
            x = cx(t["t_ms"])
            r = by_seq.get(t["sequence"])
            if r is None:
                if t["delivery"] == "dropped":
                    out.append(f'<line x1="{x:.1f}" y1="{y0 + chart_h - 8}" x2="{x:.1f}" y2="{y0 + chart_h}" stroke="{DROP_COLOR}" stroke-width="1.5"/>')
            elif r["status"] == "fail":
                y = cy(float(t["true_distance_m"]))
                out.append(f'<path d="M{x - 3:.1f} {y - 3:.1f}L{x + 3:.1f} {y + 3:.1f}M{x - 3:.1f} {y + 3:.1f}L{x + 3:.1f} {y - 3:.1f}" stroke="{FAIL_COLOR}" stroke-width="1.2"/>')
            else:
                color = NLOS_COLOR if t["obstacles"] else LOS_COLOR
                out.append(f'<circle cx="{x:.1f}" cy="{cy(float(r["distance_m"])):.1f}" r="1.8" fill="{color}"/>')

    ly = height - 42
    out += [
        f'<line x1="{LEFT}" y1="{ly + 20}" x2="{LEFT}" y2="{ly + 28}" stroke="{DROP_COLOR}" stroke-width="1.5"/>',
        _text(LEFT + 8, ly + 28, "콜백 없이 유실(아래 눈금)", 12, TEXT_COLOR),
        f'<rect x="{LEFT + 200}" y="{ly + 18}" width="20" height="12" fill="{OUTAGE_FILL}"/>',
        _text(LEFT + 226, ly + 28, "앵커 단절 구간", 12, TEXT_COLOR),
        _text(LEFT + 340, ly + 28, f"timing: {result.meta['timing']}", 12, MUTED_COLOR),
        f'<line x1="{LEFT}" y1="{ly}" x2="{LEFT + 24}" y2="{ly}" stroke="{TRUE_COLOR}" stroke-width="1.5"/>',
        _text(LEFT + 30, ly + 4, "정답 거리", 12, TEXT_COLOR),
        f'<circle cx="{LEFT + 112}" cy="{ly}" r="3" fill="{LOS_COLOR}"/>',
        _text(LEFT + 120, ly + 4, "측정값(가림 없음)", 12, TEXT_COLOR),
        f'<circle cx="{LEFT + 252}" cy="{ly}" r="3" fill="{NLOS_COLOR}"/>',
        _text(LEFT + 260, ly + 4, "측정값(벽·몸에 가림)", 12, TEXT_COLOR),
        f'<path d="M{LEFT + 408} {ly - 3}L{LEFT + 414} {ly + 3}M{LEFT + 408} {ly + 3}L{LEFT + 414} {ly - 3}" stroke="{FAIL_COLOR}" stroke-width="1.2"/>',
        _text(LEFT + 420, ly + 4, "측정 실패(정답 거리 위치)", 12, TEXT_COLOR),
        "</svg>",
    ]
    return "\n".join(out) + "\n"


def render_los_svg(layout: Layout) -> str:
    """벽에 가리는 앵커가 하나라도 있는 지점에서 모든 앵커로 가는 직선. 가림은 주황 점선, 아니면 초록 실선."""
    plan = _Plan(layout, TOP)
    width = int(LEFT + plan.width + 80)
    height = int(TOP + plan.height + 80)
    out = [_svg_open(width, height), *plan.base()]
    hits = []
    for p in layout.points:
        rays = [(a, walls_between(layout.space, (a.x, a.y), (p.x, p.y))) for a in layout.anchors]
        if not any(walls for _, walls in rays):
            continue
        for a, walls in rays:
            style = f'stroke="{NLOS_COLOR}" stroke-dasharray="6 4"' if walls else f'stroke="{LOS_COLOR}"'
            out.append(f'<line x1="{plan.x(p.x):.1f}" y1="{plan.y(p.y):.1f}" x2="{plan.x(a.x):.1f}" y2="{plan.y(a.y):.1f}" {style} stroke-width="1.6"/>')
            hits += [_intersection((a.x, a.y), (p.x, p.y), w.a, w.b) for w in walls]
    out += plan.top_layer()
    out += [f'<circle cx="{plan.x(x):.1f}" cy="{plan.y(y):.1f}" r="3.5" fill="{NLOS_COLOR}"/>' for x, y in hits]
    ly = height - 30
    out += [
        f'<line x1="{LEFT}" y1="{ly}" x2="{LEFT + 30}" y2="{ly}" stroke="{NLOS_COLOR}" stroke-dasharray="6 4" stroke-width="1.6"/>',
        _text(LEFT + 38, ly + 4, "벽에 가림(NLOS), 점 = 벽을 지나는 위치", 12, TEXT_COLOR),
        f'<line x1="{LEFT + 300}" y1="{ly}" x2="{LEFT + 330}" y2="{ly}" stroke="{LOS_COLOR}" stroke-width="1.6"/>',
        _text(LEFT + 338, ly + 4, "가리지 않음(LOS)", 12, TEXT_COLOR),
        _text(LEFT, ly + 22, f"{layout.config_version} · 굵은 검은 선 = 벽 · ■ = 앵커 · ○ = 측정 지점 · 축척 {SCALE} px/m", 12, MUTED_COLOR),
        "</svg>",
    ]
    return "\n".join(out) + "\n"


def _intersection(p, q, a, b) -> tuple[float, float]:
    d =(q[0] - p[0]) * (b[1] - a[1]) - (q[1] - p[1]) * (b[0] - a[0])
    t = ((a[0] - p[0]) * (b[1] - a[1]) - (a[1] - p[1]) * (b[0] - a[0])) / d
    return p[0] + t * (q[0] - p[0]), p[1] + t * (q[1] - p[1])


def _svg_open(width: int, height: int) -> str:
    return (
        f'<svg xmlns="http://www.w3.org/2000/svg" width="{width}" height="{height}" viewBox="0 0 {width} {height}" '
        f'font-family="{FONT}">\n<rect width="{width}" height="{height}" fill="#FFFFFF"/>'
    )


def _text(x: float, y: float, s: str, size: int, color: str, anchor: str = "start", bold: bool = False) -> str:
    weight = ' font-weight="bold"' if bold else ""
    return f'<text x="{x:.1f}" y="{y:.1f}" font-size="{size}" fill="{color}" text-anchor="{anchor}"{weight}>{escape(s)}</text>'


if __name__ == "__main__":
    if len(sys.argv) != 3:
        print(__doc__)
        sys.exit(2)
    with open(sys.argv[2], "w", encoding="utf-8") as f:
        f.write(render_los_svg(load_layout(sys.argv[1])))
