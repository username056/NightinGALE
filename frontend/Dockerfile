# 대시보드 빌드 전용. 실행 이미지는 없고, 결과(dist/)만 꺼내 서버의 호스트 Nginx 가 서빙한다.
#   서버 배포: ../infra/server/deploy-frontend.sh
#   MR 검사(CI): docker build --target check .
#   직접 빌드: docker build --build-arg VITE_USE_MOCK=false --target dist --output type=local,dest=./out .

FROM node:24-slim AS deps
WORKDIR /app
# package.json 의 devEngines 가 pnpm 버전을 정확히 요구한다
RUN npm install -g pnpm@11.17.0

# 의존성을 먼저 설치해 레이어로 캐시한다. lockfile 이 그대로면 다시 받지 않는다
COPY package.json pnpm-lock.yaml ./
RUN pnpm install --frozen-lockfile
COPY . .

# MR 검사. 결과물은 쓰지 않는다
FROM deps AS check
RUN pnpm lint && pnpm format:check && pnpm test && pnpm build

FROM deps AS build
# VITE_* 값은 빌드할 때 번들에 박힌다. 목 모드를 바꾸려면 다시 빌드해야 한다
ARG VITE_USE_MOCK=false
ARG VITE_WARD_ID=1
RUN VITE_USE_MOCK=$VITE_USE_MOCK VITE_WARD_ID=$VITE_WARD_ID pnpm build

FROM scratch AS dist
COPY --from=build /app/dist /
