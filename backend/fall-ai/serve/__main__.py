"""cd backend/fall-ai && uv run python -m serve --port 8000"""

from __future__ import annotations

import argparse
import logging

import uvicorn

from .app import create_app


def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument("--host", default="127.0.0.1")
    ap.add_argument("--port", type=int, default=8000)
    # 태그마다 0.2초에 한 번 요청이 와서 접근 로그를 남기면 금방 쌓인다. 필요할 때만 켠다
    ap.add_argument("--access-log", action="store_true")
    args = ap.parse_args()
    logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(name)s: %(message)s", force=True)
    uvicorn.run(create_app(), host=args.host, port=args.port, access_log=args.access_log)


if __name__ == "__main__":
    main()
