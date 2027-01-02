// The switch "All places" and the positions behind it. The switch stays as it is in this tab, also after
// a page and a reload. The positions are kept until the tab is loaded again, as they are always all of them.
import { useEffect, useSyncExternalStore } from 'react'
import { getPositions, type PlacePosition } from '../api/client.ts'
import { settings } from '../settings/settings.ts'
import { read, write } from '../storage.ts'

const KEY = 'curiosity.dots.1'

type State = { on: boolean; places: PlacePosition[] | null; loading: boolean; failed: boolean }

const isOn = (value: unknown): value is boolean => typeof value === 'boolean'

let state: State | undefined
const listeners = new Set<() => void>()

// The same object until something changes, as useSyncExternalStore needs it.
const get = (): State => (state ??= { on: read('session', KEY, isOn) ?? false, places: null, loading: false, failed: false })

function change(part: Partial<State>): void {
  const before = get()
  state = { ...before, ...part }
  if (state.on !== before.on) write('session', KEY, state.on)
  listeners.forEach((listener) => listener())
}

const turn = (on: boolean) => change({ on, failed: false })

/** Asks for the positions if they are wanted, and neither here nor on their way. */
function load(): void {
  const { on, places, loading } = get()
  if (!on || places || loading) return
  change({ loading: true })
  getPositions().then(
    (answer) => change({ places: answer.places, loading: false }),
    // Turned off in the meantime, there is nothing to tell.
    () => change({ loading: false, on: false, failed: get().on }),
  )
}

// "Reset all settings", also in another tab. The positions go too, so that everything is as in a new tab.
settings.subscribe(() => {
  if (settings.untouched()) change({ on: false, places: null, failed: false })
})

function subscribe(listener: () => void): () => void {
  listeners.add(listener)
  return () => listeners.delete(listener)
}

/** `wanted` says whether there is a map to show the dots on. Without one nothing is asked for. */
export function useDots(wanted: boolean) {
  const { on, places, loading, failed } = useSyncExternalStore(subscribe, get)

  useEffect(() => {
    if (wanted && on) load()
  }, [wanted, on])

  // What failed is told where it happened, and not again when the reader comes back.
  useEffect(() => () => {
    if (get().failed) change({ failed: false })
  }, [])

  return { on, places: on ? places : null, busy: on && loading, failed, turn }
}
