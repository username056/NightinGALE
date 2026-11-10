/// <reference types="vitest/config" />
import react from '@vitejs/plugin-react'
import { msw } from 'msw/vite'
import { defineConfig, loadEnv } from 'vite'

export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, process.cwd(), '')
  const target = env.DEV_PROXY_TARGET || 'http://localhost:8080'
  // 원격 서버(공용 서버 등)는 CORS 허용 Origin 에 localhost 가 없어 POST·WebSocket 이 403(Invalid CORS request)이다.
  // 개발 프록시에서만 Origin 을 그 서버 주소로 바꿔 같은 출처 요청처럼 보낸다. 로컬 백엔드는 그대로 둔다
  const remote = !/^https?:\/\/(localhost|127\.0\.0\.1)(:|\/|$)/.test(target)
  const headers = remote ? { origin: new URL(target).origin } : undefined

  return {
    // msw: 목 모드용 mockServiceWorker.js 를 서빙한다. 등록은 src/mocks/browser.ts 가 직접 한다.
    plugins: [react(), msw({ mode: 'worker-only' })],
    server: {
      port: 5173,
      // 운영은 Nginx 가 같은 도메인으로 묶는다. 개발은 여기서 백엔드로 넘긴다.
      proxy: {
        '/api': { target, changeOrigin: true, headers },
        '/actuator': { target, changeOrigin: true, headers },
        '/ws': { target, changeOrigin: true, ws: true, headers },
      },
    },
    test: {
      environment: 'jsdom',
      setupFiles: ['./src/test/setup.ts'],
    },
  }
})
