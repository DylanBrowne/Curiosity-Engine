// Which of the two maps belongs on the screen. It follows the theme of the page, also while the app is
// open, as when a device turns dark in the evening.
import { useSyncExternalStore } from 'react'
import type { MapTheme } from './style.ts'

/** As tokens.css has it: dark, unless the page says light. */
export const mapTheme = (): MapTheme => (document.documentElement.dataset.theme === 'light' ? 'light' : 'dark')

/** Calls `listener` whenever the other map is the right one. Returns how to stop. */
export function onMapTheme(listener: () => void): () => void {
  let before = mapTheme()
  const page = new MutationObserver(() => {
    if (mapTheme() === before) return
    before = mapTheme()
    listener()
  })
  page.observe(document.documentElement, { attributeFilter: ['data-theme'] })
  return () => page.disconnect()
}

export const useMapTheme = (): MapTheme => useSyncExternalStore(onMapTheme, mapTheme)
