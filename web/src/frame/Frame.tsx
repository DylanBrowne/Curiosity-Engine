import { useState, useSyncExternalStore } from 'react'
import { Link, NavLink, Outlet, ScrollRestoration, useLocation, useMatch } from 'react-router'
import { words } from '../words.ts'
import { announcements, subscribe } from './announce.ts'
import { ScreenChanged } from './screenChanged.ts'
import './Frame.css'

/** What is on every screen: the name, the menu and the place where announcements are read out. */
export function Frame() {
  const { key, pathname } = useLocation()
  // A page of a place or topic is a part of Explore, though not the screen itself.
  const onItem = useMatch('/items/:qid') !== null
  const [firstKey] = useState(key)
  const [changed, setChanged] = useState(false)
  // Set while rendering, so that the new screen already knows it when its effects run.
  if (!changed && key !== firstKey) setChanged(true)

  const said = useSyncExternalStore(subscribe, announcements)

  return (
    <ScreenChanged value={changed}>
      <header className="site wrap">
        <strong>
          <Link to="/">{words.name}</Link>
        </strong>
        <nav className="site-nav" aria-label={words.menu}>
          {/* Not a NavLink, which marks its own screen only. */}
          <Link to="/" aria-current={pathname === '/' ? 'page' : onItem ? 'true' : undefined}>
            {words.explore}
          </Link>
          <NavLink to="/settings">{words.settings.heading}</NavLink>
          <NavLink to="/about">{words.about.heading}</NavLink>
        </nav>
      </header>
      <main className="wrap">
        <Outlet />
      </main>
      {/* Only what is new is read, not the ones before it again. */}
      <output className="visually-hidden" aria-atomic="false">
        {said.map((announcement) => (
          <span key={announcement.number}>{announcement.text}</span>
        ))}
      </output>
      <ScrollRestoration />
    </ScreenChanged>
  )
}
