# 낙상 AI 추론 서버 이미지. 모델 묶음(가중치)은 이미지에 넣지 않고 볼륨으로 연결한다(커밋 안 하는 파일).
#   직접 빌드: docker build -t nightingale-fall-ai .
#   실행 예: README.md 「4. 컨테이너」

FROM python:3.12-slim

# harnet 모델 정의(ssl-wearables). 학습 때 받은 커밋으로 고정하고, 추론에 필요한 hubconf.py·sslearning/·라이선스만 남긴다.
# 원래 사전학습 가중치(model_check_point/)는 쓰지 않는다. 우리 묶음의 가중치를 불러온다
ARG SSL_WEARABLES_COMMIT=150550ea5d41800229c95e36f88f5bf0d2e7cf04
RUN apt-get update && apt-get install -y --no-install-recommends git && rm -rf /var/lib/apt/lists/* \
 && git clone https://github.com/OxWearables/ssl-wearables /tmp/ssl \
 && git -C /tmp/ssl checkout "$SSL_WEARABLES_COMMIT" \
 && mkdir /opt/ssl-wearables \
 && cp -r /tmp/ssl/hubconf.py /tmp/ssl/sslearning /tmp/ssl/LICENSE.md /opt/ssl-wearables/ \
 && rm -rf /tmp/ssl \
 && apt-get purge -y git && apt-get autoremove -y

COPY --from=ghcr.io/astral-sh/uv:0.11.2 /uv /bin/uv
WORKDIR /app
# 의존성 먼저(레이어 캐시). 코드만 바뀌면 여기부터 다시 받지 않는다
COPY pyproject.toml uv.lock ./
RUN uv sync --frozen --no-install-project --no-cache
COPY serve serve

RUN groupadd --system --gid 10002 fallai && useradd --system --uid 10002 --gid fallai fallai
USER fallai
ENV PATH=/app/.venv/bin:$PATH \
    PYTHONUNBUFFERED=1 \
    FALL_AI_HARNET_REPO=/opt/ssl-wearables \
    FALL_AI_BUNDLE=/models/current
EXPOSE 8000
HEALTHCHECK --interval=10s --timeout=3s --start-period=30s --retries=3 \
  CMD python -c "import urllib.request; urllib.request.urlopen('http://127.0.0.1:8000/health', timeout=2)"
CMD ["python", "-m", "serve", "--host", "0.0.0.0", "--port", "8000"]
