# UWB 위치 서버 이미지(S15P31C101-625). 빌드 문맥은 레포 최상위다: 위치 팀 계산 코드(embedded/uwb/positioning)와
# 공통 도면(frontend/src/mocks/data/lab-layout.json)을 함께 넣는다. 도면을 바꾸면 이미지가 바뀌어 배포 때 새로 뜬다.
#   직접 빌드: docker build -f backend/positioning-service/Dockerfile -t nightingale-positioning .
#   검사(CI): docker build -f backend/positioning-service/Dockerfile --target check .

FROM python:3.12-slim AS base
COPY --from=ghcr.io/astral-sh/uv:0.11.2 /uv /bin/uv
WORKDIR /app
# 의존성 먼저(레이어 캐시)
COPY backend/positioning-service/pyproject.toml backend/positioning-service/uv.lock ./
RUN uv sync --frozen --no-install-project --no-cache --no-dev
COPY embedded/uwb/positioning/trilat2d.py embedded/uwb/positioning/position_filter.py /app/lib/
COPY frontend/src/mocks/data/lab-layout.json /app/layout.json
COPY backend/positioning-service/posserver /app/posserver
ENV PATH=/app/.venv/bin:$PATH \
    PYTHONUNBUFFERED=1 \
    POSITIONING_LIB=/app/lib \
    LAYOUT_PATH=/app/layout.json

# 시험: 11/09 거리 기록 재생(ng-relay 와 같은 위치), 메시지 형식
FROM base AS check
RUN uv sync --frozen --no-install-project --no-cache
COPY backend/positioning-service/tests /app/tests
RUN python -m pytest -q tests

FROM base AS runtime
RUN groupadd --system --gid 10003 positioning && useradd --system --uid 10003 --gid positioning positioning
USER positioning
# 포트를 열지 않는다(MQTT 로만 주고받는다). 살아 있는지는 compose 의 restart 와 로그로 본다
CMD ["python", "-m", "posserver"]
