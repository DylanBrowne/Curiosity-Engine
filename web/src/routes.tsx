import type { RouteObject } from 'react-router'
import { Frame } from './frame/Frame.tsx'
import { NotFound } from './frame/NotFound.tsx'
import { Start } from './frame/Start.tsx'

export const routes: RouteObject[] = [
  {
    path: '/',
    Component: Frame,
    children: [
      { index: true, Component: Start },
      { path: '*', Component: NotFound },
    ],
  },
]
