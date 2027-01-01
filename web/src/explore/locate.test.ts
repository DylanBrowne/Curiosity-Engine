import { act, renderHook } from '@testing-library/react'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { settings } from '../settings/settings.ts'
import { locationStandIn } from '../test-standin-location.ts'
import { forgetPosition, locate, mayAskSilently, usePermission, usePosition } from './locate.ts'

beforeEach(() => {
  vi.useFakeTimers()
  forgetPosition()
  localStorage.clear()
  settings.reset()
})
afterEach(() => {
  vi.useRealTimers()
})

const settle = () => act(async () => {})

/** What has become of a search so far. */
function watch(patience: 3_000 | 10_000, signal?: AbortSignal) {
  const got: { found?: unknown } = {}
  void locate(patience, signal).then((found) => (got.found = found))
  return got
}

const held = () => renderHook(() => usePosition()).result

test('a position that comes is given and held, without high accuracy and up to 5 minutes old', async () => {
  const browser = locationStandIn('granted')
  const got = watch(3_000)
  await settle()

  await browser.come(47.652137, -122.350418)

  expect(got.found).toEqual({ lat: 47.652137, lon: -122.350418 })
  expect(held().current).toEqual({ lat: 47.652137, lon: -122.350418 })
  expect(browser.asked[0]!.options).toMatchObject({ enableHighAccuracy: false, maximumAge: 300_000 })
})

test('with a permission that is granted, the patience counts from the start', async () => {
  const browser = locationStandIn('granted')
  const got = watch(3_000)
  await settle()

  await act(() => vi.advanceTimersByTimeAsync(2_999))
  expect(got.found).toBeUndefined()
  await act(() => vi.advanceTimersByTimeAsync(1))
  expect(got.found).toBe('notFound')

  // What comes later changes nothing.
  await browser.come(47.6, -122.3)
  expect(held().current).toBe(null)
})

test('while the question is open, no time counts: the patience starts with the yes', async () => {
  const browser = locationStandIn('prompt')
  const got = watch(10_000)
  await settle()

  await act(() => vi.advanceTimersByTimeAsync(20_000))
  expect(got.found).toBeUndefined()
  // The browser's own limit would count the question in some browsers, so it is far longer.
  expect(browser.asked[0]!.options.timeout).toBeGreaterThan(60_000)

  await browser.change('granted')
  await act(() => vi.advanceTimersByTimeAsync(9_999))
  expect(got.found).toBeUndefined()
  await act(() => vi.advanceTimersByTimeAsync(1))
  expect(got.found).toBe('notFound')
})

test('where the permission cannot be asked about, the browser is given the patience itself', async () => {
  const browser = locationStandIn('unknown')
  watch(10_000)
  await settle()

  expect(browser.asked[0]!.options.timeout).toBe(10_000)
})

test.each([
  [1, 'denied'],
  [2, 'notFound'],
  [3, 'notFound'],
] as const)('the error %i of the browser is %s', async (code, expected) => {
  const browser = locationStandIn('prompt')
  const got = watch(10_000)
  await settle()

  await browser.refuse(code)

  expect(got.found).toBe(expected)
  expect(held().current).toBe(null)
})

test('a browser without a location finds none', async () => {
  vi.stubGlobal('navigator', { language: 'en-US' })

  const got = watch(3_000)
  await settle()

  expect(got.found).toBe('notFound')
  expect(await mayAskSilently()).toBe(false)
})

test('a search that was given up asks nothing more and keeps nothing', async () => {
  const browser = locationStandIn('granted')
  const stop = new AbortController()
  watch(10_000, stop.signal)
  await settle()

  stop.abort()
  await browser.come(47.6, -122.3)

  expect(held().current).toBe(null)
})

test('a position that is on its way when it is forgotten is not held', async () => {
  const browser = locationStandIn('granted')
  watch(10_000)
  await settle()

  act(() => forgetPosition())
  await browser.come(47.6, -122.3)

  expect(held().current).toBe(null)
})

test('"Never" forgets the position', async () => {
  const browser = locationStandIn('granted')
  watch(10_000)
  await settle()
  await browser.come(47.6, -122.3)
  const position = held()

  act(() => settings.set({ location: 'never' }))

  expect(position.current).toBe(null)
})

test.each([
  ['granted', true],
  ['prompt', false],
  ['denied', false],
  ['unknown', false],
] as const)('a permission that is %s may be used silently: %s', async (permission, may) => {
  const browser = locationStandIn(permission)

  expect(await mayAskSilently()).toBe(may)
  expect(browser.asked).toHaveLength(0)
})

test.each(['prompt', 'granted', 'denied', 'unknown'] as const)('a screen is told that the permission is %s', async (permission) => {
  locationStandIn(permission)
  const { result } = renderHook(() => usePermission())
  expect(result.current).toBe(null)

  await settle()

  expect(result.current).toBe(permission)
})

test('what a screen is told follows the permission', async () => {
  const browser = locationStandIn('prompt')
  const { result } = renderHook(() => usePermission())
  await settle()

  for (const next of ['granted', 'denied', 'prompt'] as const) {
    await browser.change(next)
    expect(result.current).toBe(next)
  }
})

test('a refusal that leaves the permission as it was is not a block', async () => {
  const browser = locationStandIn('prompt')
  const got = watch(10_000)
  await settle()

  await browser.dismiss()
  await settle()

  expect(got.found).toBe('notShared')
})
