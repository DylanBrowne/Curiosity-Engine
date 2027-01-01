// Where the reader is. The position stays in memory: it is never stored and never sent, only used
// for the sides of a part of the map (rounded, see geo.ts) and for distances.
import { useEffect, useState, useSyncExternalStore } from 'react'
import type { Point } from '../geo.ts'
import { settings } from '../settings/settings.ts'

// 'notShared': refused, but not for good, as when the browser's question is closed without an answer.
export type Found = Point | 'denied' | 'notShared' | 'notFound'

// A position this old is as good as a new one for what is around someone.
const OLDEST = 5 * 60_000
// Only against a browser that never answers: in some its limit counts while its question is open.
const STUCK = 5 * 60_000
// The code of a GeolocationPositionError.
const PERMISSION_DENIED = 1

let held: Point | null = null
// Raised by forgetting, so that a position that is on its way then is not held.
let forgotten = 0
const listeners = new Set<() => void>()

function hold(position: Point | null): void {
  held = position
  listeners.forEach((listener) => listener())
}

export function forgetPosition(): void {
  forgotten += 1
  hold(null)
}

// "Never" and "Reset all settings" forget what is known, also if another tab did it.
settings.subscribe(() => {
  if (settings.get().location === 'never' || settings.untouched()) forgetPosition()
})

function subscribe(listener: () => void): () => void {
  listeners.add(listener)
  return () => listeners.delete(listener)
}

export const usePosition = (): Point | null => useSyncExternalStore(subscribe, () => held)

/** What the browser says about the permission, or null if it cannot say. */
async function permission(): Promise<PermissionStatus | null> {
  if (!('permissions' in navigator)) return null
  try {
    return await navigator.permissions.query({ name: 'geolocation' })
  } catch {
    return null
  }
}

/** The permission as the browser has it now, 'unknown' if it cannot say. The reader is not asked. */
export async function permissionState(): Promise<PermissionState | 'unknown'> {
  return (await permission())?.state ?? 'unknown'
}

/**
 * The permission as the browser has it, for a screen, which follows it: 'unknown' if the browser
 * cannot say, null until it has said.
 */
export function usePermission(): PermissionState | 'unknown' | null {
  const [state, setState] = useState<PermissionState | 'unknown' | null>(null)
  useEffect(() => {
    let wanted = true
    let status: PermissionStatus | null = null
    const tell = () => setState(status?.state ?? 'unknown')
    void permission().then((found) => {
      if (!wanted) return
      status = found
      status?.addEventListener('change', tell)
      tell()
    })
    return () => {
      wanted = false
      status?.removeEventListener('change', tell)
    }
  }, [])
  return state
}

/**
 * Looks for the reader, which makes the browser ask if it has to. `patience` counts from the moment
 * the browser may look, not while its question is open. `signal` gives the search up: a position
 * that comes then is not held.
 */
export async function locate(patience: 3_000 | 10_000, signal?: AbortSignal): Promise<Found> {
  if (!('geolocation' in navigator)) return 'notFound'
  const status = await permission()
  if (signal?.aborted) return 'notFound'
  const asked = forgotten

  return new Promise((resolve) => {
    let clock: ReturnType<typeof setTimeout> | undefined
    let over = false
    const done = (found: Found) => {
      if (over) return
      over = true
      clearTimeout(clock)
      status?.removeEventListener('change', startClock)
      signal?.removeEventListener('abort', giveUp)
      if (typeof found === 'object' && asked === forgotten) hold(found)
      resolve(found)
    }
    const giveUp = () => done('notFound')
    const startClock = () => {
      if (status?.state === 'granted') clock ??= setTimeout(giveUp, patience)
    }
    signal?.addEventListener('abort', giveUp)
    status?.addEventListener('change', startClock)
    startClock()
    navigator.geolocation.getCurrentPosition(
      ({ coords }) => done({ lat: coords.latitude, lon: coords.longitude }),
      (error) => {
        if (error.code !== PERMISSION_DENIED) return done('notFound')
        // The answer is there: only what kind it is has still to be asked.
        clearTimeout(clock)
        void permission().then((now) => done(now?.state === 'denied' ? 'denied' : 'notShared'))
      },
      { enableHighAccuracy: false, maximumAge: OLDEST, timeout: status ? STUCK : patience },
    )
  })
}
