import { act, renderHook } from '@testing-library/react'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'

const KEY = 'curiosity.settings.1'

const first = {
  appearance: 'system',
  contrast: 'system',
  motion: 'system',
  text: 'normal',
  distances: 'mi',
  location: 'ask',
  directions: 'ask',
}

beforeEach(() => {
  vi.resetModules()
})

afterEach(() => {
  vi.restoreAllMocks()
  localStorage.clear()
})

/** The module as after a new load of the page. */
const load = () => import('./settings.ts')

test.each([
  ['en-US', 'mi'],
  ['en-GB', 'mi'],
  ['de-DE', 'km'],
  ['en-CA', 'km'],
])('firstValues for %s have %s', async (language, unit) => {
  vi.spyOn(navigator, 'language', 'get').mockReturnValue(language)
  const { settings } = await load()

  expect(settings.get()).toEqual({ ...first, distances: unit })
})

test('a change is there after the next load', async () => {
  const before = await load()
  before.settings.set({ appearance: 'light' })
  before.settings.set({ text: 'larger' })
  vi.resetModules()

  const { settings } = await load()

  expect(settings.get()).toEqual({ ...first, appearance: 'light', text: 'larger' })
})

test.each([
  ['no JSON', '{'],
  ['no object', '"dark"'],
  ['nothing inside', 'null'],
])('oldOrBrokenDataIsThrownAway: %s', async (_case, stored) => {
  localStorage.setItem(KEY, stored)
  const { settings } = await load()

  expect(settings.get()).toEqual(first)
})

test('oldOrBrokenDataIsThrownAway: only the wrong field falls back', async () => {
  localStorage.setItem(KEY, JSON.stringify({ appearance: 'purple', text: 'large', motion: 3, fromBefore: true }))
  const { settings } = await load()

  expect(settings.get()).toEqual({ ...first, text: 'large' })
})

test('forbiddenStorageChangesNothing', async () => {
  vi.spyOn(window, 'localStorage', 'get').mockImplementation(() => {
    throw new DOMException('no', 'SecurityError')
  })
  const { settings } = await load()

  settings.set({ appearance: 'dark' })
  settings.set({ distances: 'km' })

  expect(settings.get()).toEqual({ ...first, appearance: 'dark', distances: 'km' })
})

test('resetPutsAllBack', async () => {
  const before = await load()
  before.settings.set({ appearance: 'dark', distances: 'km', location: 'never', directions: 'waze' })

  before.settings.reset()

  expect(before.settings.get()).toEqual(first)
  vi.resetModules()
  const { settings } = await load()
  expect(settings.get()).toEqual(first)
})

test('a screen sees a change at once', async () => {
  const { settings, useSettings } = await load()
  const screen = renderHook(() => useSettings())

  act(() => settings.set({ contrast: 'on' }))

  expect(screen.result.current.contrast).toBe('on')
})

test('a change in another tab is taken over', async () => {
  const { useSettings } = await load()
  const screen = renderHook(() => useSettings())
  const otherTab = (key: string | null) => act(() => void window.dispatchEvent(new StorageEvent('storage', { key })))

  localStorage.setItem(KEY, JSON.stringify({ motion: 'less' }))
  otherTab(KEY)
  expect(screen.result.current.motion).toBe('less')

  // The other tab cleared all of the storage.
  localStorage.clear()
  otherTab(null)
  expect(screen.result.current.motion).toBe('system')
})

// Partial allows it, and a screen must never get a setting without a value.
test('a change to nothing is the first value', async () => {
  const { settings } = await load()
  settings.set({ text: 'large' })

  settings.set({ text: undefined })

  expect(settings.get()).toEqual(first)
})

test('the store knows what the reader has chosen, also if it equals the first value', async () => {
  const { settings } = await load()
  expect(settings.chose('location')).toBe(false)

  settings.set({ location: 'ask' })
  expect(settings.chose('location')).toBe(true)
  vi.resetModules()
  expect((await load()).settings.chose('location')).toBe(true)

  settings.reset()
  expect(settings.chose('location')).toBe(false)
})
