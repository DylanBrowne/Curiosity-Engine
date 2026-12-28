import { use, useEffect, useRef, type RefObject } from 'react'
import { useLocation } from 'react-router'
import { words } from '../words.ts'
import { ScreenChanged } from './screenChanged.ts'

/**
 * Names the tab after the screen and moves the focus to its heading, so that a keyboard or screen
 * reader user starts there. Not at the first load, where the browser starts at the top by itself.
 *
 * Give the ref to the h1, together with tabIndex={-1}. Explore passes the name of the app.
 */
export function useHeading(title: string): RefObject<HTMLHeadingElement | null> {
  const heading = useRef<HTMLHeadingElement>(null)
  const changed = use(ScreenChanged)
  // Two pages can use one component, so the address counts too. A new set on Explore keeps it.
  const { pathname } = useLocation()

  useEffect(() => {
    document.title = title === words.name ? title : words.title(title)
  }, [title])

  useEffect(() => {
    // The router restores the scroll position, so the focus must not move the page.
    if (changed) heading.current?.focus({ preventScroll: true })
    // eslint-disable-next-line react-hooks/exhaustive-deps -- `changed` turning true is not a new screen.
  }, [title, pathname])

  return heading
}
