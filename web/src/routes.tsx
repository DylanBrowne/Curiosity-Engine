import type { RouteObject } from 'react-router'
import { Explore } from './explore/Explore.tsx'
import { Frame } from './frame/Frame.tsx'
import { NotFound } from './frame/NotFound.tsx'
import { BrokenScreen } from './frame/Trouble.tsx'

export const routes: RouteObject[] = [
  {
    path: '/',
    Component: Frame,
    // For an error in the frame itself. One in a screen is caught below, so that the menu stays.
    errorElement: (
      <main className="wrap">
        <BrokenScreen />
      </main>
    ),
    children: [
      {
        errorElement: <BrokenScreen />,
        children: [
          { index: true, Component: Explore },
          { path: '*', Component: NotFound },
        ],
      },
    ],
  },
]
