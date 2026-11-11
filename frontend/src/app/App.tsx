import { useState } from 'react'
import { createBrowserRouter, RouterProvider } from 'react-router'
import { AppProviders, type AppServices } from './AppProviders.tsx'
import { routes } from './routes.ts'
import { Stage } from './Stage.tsx'

export function App(services: AppServices) {
  const [router] = useState(() => createBrowserRouter(routes))
  return (
    <AppProviders {...services}>
      <Stage>
        <RouterProvider router={router} />
      </Stage>
    </AppProviders>
  )
}
