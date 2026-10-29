import { useState } from 'react'
import { createBrowserRouter, RouterProvider } from 'react-router'
import { AppProviders, type AppServices } from './AppProviders.tsx'
import { routes } from './routes.ts'

export function App(services: AppServices) {
  const [router] = useState(() => createBrowserRouter(routes))
  return (
    <AppProviders {...services}>
      <RouterProvider router={router} />
    </AppProviders>
  )
}
