import { use, useEffect, useRef, type RefObject } from 'react'
import { useLocation } from 'react-router'
import { words } from '../words.ts'
import { ScreenChanged } from './screenChanged.ts'

/**
 * Names the tab after the screen and moves the focus to its heading, so that a keyboard or screen
 * reader user starts there. Not at the first load, where the browser starts at the top by itself.
 *
 * Give the ref to the h1, together with tabIndex={-1}. Explore passes the name of the app.
 * `ready` is false while the heading is there but does not have its words yet: the focus waits.
 */
export function useHeading(title: string, ready = true): RefObject<HTMLHeadingElement | null> {
  const heading = useRef<HTMLHeadingElement>(null)
  const changed = use(ScreenChanged)
  // Two pages can use one component, so the address counts too. A new set on Explore keeps it.
  const { pathname } = useLocation()
  // Set until the new screen's heading has had its turn: it can come only after loading.
  const owed = useRef<{ had: Element | null } | null>(null)

  useEffect(() => {
    document.title = title === words.name ? title : words.title(title)
  }, [title])

  useEffect(() => {
    owed.current = changed ? { had: document.activeElement } : null
    // eslint-disable-next-line react-hooks/exhaustive-deps -- `changed` turning true is not a new screen.
  }, [pathname])

  useEffect(() => {
    if (!ready || !heading.current || !owed.current) return
    const { had } = owed.current
    owed.current = null
    // Not if the reader has put the focus somewhere else while the heading was on its way.
    const now = document.activeElement
    // The router restores the scroll position, so the focus must not move the page.
    if (now === had || now === document.body) heading.current.focus({ preventScroll: true })
  })

  return heading
}
