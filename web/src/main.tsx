import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import { createBrowserRouter } from 'react-router'
import { RouterProvider } from 'react-router/dom'
import { oneScreen } from './frame/oneScreen.ts'
import '@fontsource-variable/mona-sans/wght.css'
import './styles/tokens.css'
import './styles/base.css'
import { routes } from './routes.tsx'
import { applySettings } from './settings/apply.ts'

const root = document.getElementById('root')
if (!root) throw new Error('index.html has no element "root"')

// Before the first drawing, so that nothing shows in other colors or another size.
applySettings()
oneScreen()

createRoot(root).render(
  <StrictMode>
    <RouterProvider router={createBrowserRouter(routes)} />
  </StrictMode>,
)
