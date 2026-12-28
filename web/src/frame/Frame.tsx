import { useState, useSyncExternalStore } from 'react'
import { Link, NavLink, Outlet, ScrollRestoration, useLocation } from 'react-router'
import { words } from '../words.ts'
import { latestAnnouncement, subscribe } from './announce.ts'
import { ScreenChanged } from './screenChanged.ts'
import './Frame.css'

/** What is on every screen: the name, the menu and the place where announcements are read out. */
export function Frame() {
  const { key } = useLocation()
  const [firstKey] = useState(key)
  const [changed, setChanged] = useState(false)
  // Set while rendering, so that the new screen already knows it when its effects run.
  if (!changed && key !== firstKey) setChanged(true)

  const announcement = useSyncExternalStore(subscribe, latestAnnouncement)

  return (
    <ScreenChanged value={changed}>
      <header className="site wrap">
        <strong>
          <Link to="/">{words.name}</Link>
        </strong>
        <nav className="site-nav" aria-label={words.menu}>
          <NavLink to="/" end>
            {words.explore}
          </NavLink>
        </nav>
      </header>
      <main className="wrap">
        <Outlet />
      </main>
      <output className="visually-hidden">
        <span key={announcement.number}>{announcement.text}</span>
      </output>
      <ScrollRestoration />
    </ScreenChanged>
  )
}
