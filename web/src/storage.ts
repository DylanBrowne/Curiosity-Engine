// The browser's storage can be full, forbidden or hold what an older version wrote. None of that may
// stop the app: it only remembers less.
type Store = 'local' | 'session'

// Asked each time, because even reaching for the storage can throw.
const storage = (store: Store) => (store === 'local' ? window.localStorage : window.sessionStorage)

/** What is stored, or null if there is nothing, it cannot be read or `valid` refuses it. */
export function read<T>(store: Store, key: string, valid: (x: unknown) => x is T): T | null {
  try {
    const stored = storage(store).getItem(key)
    if (stored === null) return null
    const value: unknown = JSON.parse(stored)
    return valid(value) ? value : null
  } catch {
    return null
  }
}

export function write(store: Store, key: string, value: unknown): void {
  try {
    storage(store).setItem(key, JSON.stringify(value))
  } catch {
    // Nothing to do: the value is only forgotten sooner.
  }
}
