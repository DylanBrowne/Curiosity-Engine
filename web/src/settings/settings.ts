// The settings of the reader, kept in this browser. Only what was chosen is stored, so everything
// else still has its first value.
import { useSyncExternalStore } from 'react'
import { read, write } from '../storage.ts'

export type Settings = {
  appearance: 'system' | 'light' | 'dark'
  contrast: 'system' | 'on' | 'off'
  motion: 'system' | 'less' | 'full'
  text: 'normal' | 'large' | 'larger'
  distances: 'mi' | 'km'
  location: 'always' | 'ask' | 'never'
  directions: 'ask' | 'google' | 'apple' | 'waze'
}

const KEY = 'curiosity.settings.1'

const choices: { [K in keyof Settings]: readonly Settings[K][] } = {
  appearance: ['system', 'light', 'dark'],
  contrast: ['system', 'on', 'off'],
  motion: ['system', 'less', 'full'],
  text: ['normal', 'large', 'larger'],
  distances: ['mi', 'km'],
  location: ['always', 'ask', 'never'],
  directions: ['ask', 'google', 'apple', 'waze'],
}

function firstValues(): Settings {
  const miles = ['en-us', 'en-gb'].includes(navigator.language.toLowerCase())
  return {
    appearance: 'system',
    contrast: 'system',
    motion: 'system',
    text: 'normal',
    distances: miles ? 'mi' : 'km',
    location: 'ask',
    directions: 'ask',
  }
}

const isObject = (value: unknown): value is Record<string, unknown> => typeof value === 'object' && value !== null
const isSetting = (key: string): key is keyof Settings => key in choices

/** The fields that hold one of their choices. Each wrong one is left out by itself. */
function usable(stored: Record<string, unknown>): Partial<Settings> {
  const result: Partial<Settings> = {}
  const take = <K extends keyof Settings>(key: K) => {
    const allowed: readonly Settings[K][] = choices[key]
    const found = allowed.find((choice) => choice === stored[key])
    if (found !== undefined) result[key] = found
  }
  Object.keys(choices).filter(isSetting).forEach(take)
  return result
}

const load = () => usable(read('local', KEY, isObject) ?? {})

// Held in memory too, so that a change works until the tab closes if the storage does not.
let chosen: Partial<Settings> | undefined
let current: Settings | undefined
const listeners = new Set<() => void>()

// The same object until something changes, as useSyncExternalStore needs it.
function get(): Settings {
  chosen ??= load()
  current ??= { ...firstValues(), ...chosen }
  return current
}

function replace(next: Partial<Settings>): void {
  chosen = next
  current = undefined
  listeners.forEach((listener) => listener())
}

function save(next: Partial<Settings>): void {
  write('local', KEY, next)
  replace(next)
}

function subscribe(listener: () => void): () => void {
  listeners.add(listener)
  return () => listeners.delete(listener)
}

// Another tab of this browser changed the settings. Without a key, it cleared all of the storage.
window.addEventListener('storage', (event) => {
  if (event.key === KEY || event.key === null) replace(load())
})

export const settings = {
  get,
  /** Whether the reader has chosen this one, also if it equals its first value. */
  chose: (key: keyof Settings) => key in (chosen ?? load()),
  set: (change: Partial<Settings>) => save(usable({ ...(chosen ?? load()), ...change })),
  reset: () => save({}),
  /** Whether nothing is chosen: at first, and after "Reset all settings", also in another tab. */
  untouched: () => Object.keys(chosen ?? load()).length === 0,
  subscribe,
}

export function useSettings(): Settings {
  return useSyncExternalStore(subscribe, get)
}
