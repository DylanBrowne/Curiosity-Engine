import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { applySettings } from './apply.ts'
import { settings } from './settings.ts'

/** A device whose preferences the test can change. jsdom has none. */
function device(...preferred: string[]) {
  const matching = new Set(preferred)
  const listeners = new Map<string, Set<() => void>>()
  vi.stubGlobal('matchMedia', (query: string) => {
    const own = listeners.get(query) ?? new Set<() => void>()
    listeners.set(query, own)
    return {
      get matches() {
        return matching.has(query)
      },
      addEventListener: (_type: string, listener: () => void) => own.add(listener),
      removeEventListener: (_type: string, listener: () => void) => own.delete(listener),
    }
  })
  return {
    prefer(query: string, on: boolean) {
      if (on) matching.add(query)
      else matching.delete(query)
      listeners.get(query)?.forEach((listener) => listener())
    },
  }
}

const LIGHT = '(prefers-color-scheme: light)'
const CONTRAST = '(prefers-contrast: more)'
const STILL = '(prefers-reduced-motion: reduce)'

const onPage = () => {
  const { theme, contrast, motion, text } = document.documentElement.dataset
  return { theme, contrast, motion, text }
}

let stop: () => void = () => undefined

beforeEach(() => settings.reset())
afterEach(() => stop())

test('the values are on the page at once', () => {
  device()

  stop = applySettings()

  expect(onPage()).toEqual({ theme: 'dark', contrast: 'normal', motion: 'full', text: 'normal' })
})

test('followsTheDevice', () => {
  const its = device()
  stop = applySettings()

  its.prefer(LIGHT, true)
  its.prefer(CONTRAST, true)
  its.prefer(STILL, true)
  expect(onPage()).toEqual({ theme: 'light', contrast: 'more', motion: 'less', text: 'normal' })

  its.prefer(LIGHT, false)
  its.prefer(CONTRAST, false)
  its.prefer(STILL, false)
  expect(onPage()).toEqual({ theme: 'dark', contrast: 'normal', motion: 'full', text: 'normal' })
})

test('a setting wins over the device', () => {
  device(LIGHT, CONTRAST, STILL)
  stop = applySettings()

  settings.set({ appearance: 'dark', contrast: 'off', motion: 'full', text: 'large' })

  expect(onPage()).toEqual({ theme: 'dark', contrast: 'normal', motion: 'full', text: 'large' })
})

test('a setting also holds where the device prefers nothing', () => {
  device()
  stop = applySettings()

  settings.set({ appearance: 'light', contrast: 'on', motion: 'less', text: 'larger' })

  expect(onPage()).toEqual({ theme: 'light', contrast: 'more', motion: 'less', text: 'larger' })
})

test('nothing changes after it was stopped', () => {
  const its = device()
  applySettings()()

  its.prefer(LIGHT, true)
  settings.set({ text: 'large' })

  expect(onPage()).toEqual({ theme: 'dark', contrast: 'normal', motion: 'full', text: 'normal' })
})
