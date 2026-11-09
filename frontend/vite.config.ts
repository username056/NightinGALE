/// <reference types="vitest/config" />
import react from '@vitejs/plugin-react'
import { msw } from 'msw/vite'
import { defineConfig, loadEnv } from 'vite'

export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, process.cwd(), '')
  const target = env.DEV_PROXY_TARGET || 'http://localhost:8080'
  // 원격 서버(https)로 넘길 때는 출처(Origin)를 그 서버로 바꾼다. 운영 서버는 자기 도메인만 허용해 localhost 출처의
  // REST(CORS)·WebSocket 을 403 으로 거절한다. 로컬 백엔드(localhost:8080)는 localhost:5173 을 허용하므로 그대로 둔다
  const originFix = target.startsWith('https://') ? { headers: { origin: target } } : {}

  return {
    // msw: 목 모드용 mockServiceWorker.js 를 서빙한다. 등록은 src/mocks/browser.ts 가 직접 한다.
    plugins: [react(), msw({ mode: 'worker-only' })],
    server: {
      port: 5173,
      // 운영은 Nginx 가 같은 도메인으로 묶는다. 개발은 여기서 백엔드로 넘긴다.
      proxy: {
        '/api': { target, changeOrigin: true, ...originFix },
        '/actuator': { target, changeOrigin: true, ...originFix },
        '/ws': { target, changeOrigin: true, ws: true, ...originFix },
      },
    },
    test: {
      environment: 'jsdom',
      setupFiles: ['./src/test/setup.ts'],
    },
  }
})
