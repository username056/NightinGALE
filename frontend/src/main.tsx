import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import { App } from './app/App.tsx'
import { config } from './config.ts'
import './index.css'
import { createBrowserPlatform } from './platform/index.ts'
import { browserSocketFactory, type SocketFactory } from './realtime/socket.ts'
import { startDisplay } from './platform/display.ts'

async function bootstrap() {
  startDisplay()

  let socketFactory: SocketFactory = browserSocketFactory
  if (config.useMock) {
    // 목은 필요할 때만 불러온다. 실제 서버 모드 번들에는 실행 경로가 없다.
    const { enableMocks } = await import('./mocks/browser.ts')
    socketFactory = (await enableMocks()).socketFactory
  }

  createRoot(document.getElementById('root')!).render(
    <StrictMode>
      <App platform={createBrowserPlatform()} socketFactory={socketFactory} />
    </StrictMode>,
  )
}

void bootstrap()
