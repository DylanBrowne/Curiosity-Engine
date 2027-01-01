import type { RouteObject } from 'react-router'
import { AboutPage } from './about/AboutPage.tsx'
import { Explore } from './explore/Explore.tsx'
import { Frame } from './frame/Frame.tsx'
import { NotFound } from './frame/NotFound.tsx'
import { BrokenScreen } from './frame/Trouble.tsx'
import { ItemPage } from './item/ItemPage.tsx'
import { loadItem } from './item/pages.ts'
import { SettingsPage } from './settings/SettingsPage.tsx'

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
          // Nothing to wait for: the loader does not wait for the answer.
          { path: 'items/:qid', loader: loadItem, Component: ItemPage, HydrateFallback: () => null },
          { path: 'settings', Component: SettingsPage },
          { path: 'about', Component: AboutPage },
          { path: '*', Component: NotFound },
        ],
      },
    ],
  },
]
