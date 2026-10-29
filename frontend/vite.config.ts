/// <reference types="vitest/config" />
import react from '@vitejs/plugin-react'
import { msw } from 'msw/vite'
import { defineConfig, loadEnv } from 'vite'

export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, process.cwd(), '')
  const target = env.DEV_PROXY_TARGET || 'http://localhost:8080'

  return {
    // msw: 목 모드용 mockServiceWorker.js 를 서빙한다. 등록은 src/mocks/browser.ts 가 직접 한다.
    plugins: [react(), msw({ mode: 'worker-only' })],
    server: {
      port: 5173,
      // 운영은 Nginx 가 같은 도메인으로 묶는다. 개발은 여기서 백엔드로 넘긴다.
      proxy: {
        '/api': { target, changeOrigin: true },
        '/actuator': { target, changeOrigin: true },
        '/ws': { target, changeOrigin: true, ws: true },
      },
    },
    test: {
      environment: 'jsdom',
      setupFiles: ['./src/test/setup.ts'],
    },
  }
})
