"""위치 팀 계산 코드(embedded/uwb/positioning: trilat2d, position_filter)를 불러온다.

컨테이너는 POSITIONING_LIB(이미지 안 /app/lib)에, 레포에서는 embedded/uwb/positioning 에서 찾는다.
"""
from __future__ import annotations

import os
import sys
from pathlib import Path

def load():
    path = os.environ.get("POSITIONING_LIB") or str(
        Path(__file__).resolve().parents[3] / "embedded" / "uwb" / "positioning"
    )
    if path not in sys.path:
        sys.path.insert(0, path)
    from position_filter import PositionFilter  # noqa: E402  위치 팀 코드
    from trilat2d import solve_xy  # noqa: E402

    return solve_xy, PositionFilter
