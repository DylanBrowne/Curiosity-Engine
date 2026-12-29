import { useCallback, useSyncExternalStore } from 'react'

/** Whether the screen matches, also after it has changed. */
export function useMediaQuery(query: string): boolean {
  const subscribe = useCallback(
    (listener: () => void) => {
      const screen = window.matchMedia(query)
      screen.addEventListener('change', listener)
      return () => screen.removeEventListener('change', listener)
    },
    [query],
  )
  return useSyncExternalStore(subscribe, () => window.matchMedia(query).matches)
}
