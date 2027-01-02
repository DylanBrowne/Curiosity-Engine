// What outlives the screen: the switch in this tab, and the positions until it is loaded again.
import { act, renderHook } from '@testing-library/react'
import { beforeEach, expect, test, vi } from 'vitest'
import { settle, standIn } from '../test-standin.ts'

const POSITIONS = { places: [{ qid: 'Q1', lat: 47.6, lon: -122.3 }] }

beforeEach(() => {
  sessionStorage.clear()
  localStorage.clear()
})

/** The app as the tab has just loaded it, with what an earlier load has stored. */
async function loaded() {
  vi.resetModules()
  const { useDots } = await import('./dots.ts')
  const { settings } = await import('../settings/settings.ts')
  const look = (wanted = true) => renderHook((given: boolean) => useDots(given), { initialProps: wanted })
  return { look, settings }
}

const asked = (calls: ReturnType<typeof standIn>) => calls.map((call) => call.url.pathname)

test('a new tab starts with the switch off, and asks for nothing', async () => {
  const calls = standIn()
  const { look } = await loaded()

  expect(look().result.current).toMatchObject({ on: false, places: null, busy: false, failed: false })
  expect(calls).toHaveLength(0)
})

test('the positions are asked for once, however often the switch and the screen change', async () => {
  const calls = standIn(() => POSITIONS)
  const { look } = await loaded()
  const first = look()

  act(() => first.result.current.turn(true))
  await settle()
  expect(first.result.current).toMatchObject({ on: true, places: POSITIONS.places, busy: false })
  act(() => first.result.current.turn(false))
  expect(first.result.current).toMatchObject({ on: false, places: null })
  act(() => first.result.current.turn(true))
  first.unmount()
  const again = look()
  await settle()

  expect(again.result.current).toMatchObject({ on: true, places: POSITIONS.places })
  expect(asked(calls)).toEqual(['/api/v1/suggestions/positions'])
})

test('a reload keeps the switch on and asks anew, but not before there is a map to show them on', async () => {
  const calls = standIn(() => POSITIONS)
  const before = await loaded()
  const { result } = before.look()
  act(() => result.current.turn(true))
  await settle()

  const after = await loaded()
  const screen = after.look(false)
  await settle()
  expect(calls).toHaveLength(1)

  screen.rerender(true)
  await settle()
  expect(calls).toHaveLength(2)
  expect(screen.result.current).toMatchObject({ on: true, places: POSITIONS.places })
})

test('a failure turns the switch off and says so, and the next click tries again', async () => {
  const calls = standIn()
  const { look } = await loaded()
  const { result } = look()

  act(() => result.current.turn(true))
  expect(result.current).toMatchObject({ on: true, busy: true, failed: false })
  calls[0]!.answer(503)
  await settle()
  expect(result.current).toMatchObject({ on: false, busy: false, failed: true })

  act(() => result.current.turn(true))
  expect(result.current).toMatchObject({ on: true, busy: true, failed: false })
  calls[1]!.answer(POSITIONS)
  await settle()
  expect(result.current).toMatchObject({ on: true, places: POSITIONS.places, failed: false })
})

test('a failure is not kept for the next load of the tab as a switch that is on', async () => {
  const calls = standIn()
  const before = await loaded()
  const { result } = before.look()
  act(() => result.current.turn(true))
  calls[0]!.answer(503)
  await settle()

  const after = await loaded()
  expect(after.look().result.current.on).toBe(false)
  await settle()
  expect(calls).toHaveLength(1)
})

test('turned off before the answer came: nobody is told of a failure', async () => {
  const calls = standIn()
  const { look } = await loaded()
  const { result } = look()

  act(() => result.current.turn(true))
  act(() => result.current.turn(false))
  calls[0]!.answer(503)
  await settle()

  expect(result.current).toMatchObject({ on: false, failed: false })
})

test('what failed is forgotten once the reader has left the screen', async () => {
  const calls = standIn()
  const { look } = await loaded()
  const first = look()
  act(() => first.result.current.turn(true))
  calls[0]!.answer(503)
  await settle()
  expect(first.result.current.failed).toBe(true)

  first.unmount()

  expect(look().result.current.failed).toBe(false)
})

test('"Reset all settings" turns the switch off, and another setting does not', async () => {
  standIn(() => POSITIONS)
  const { look, settings } = await loaded()
  const { result } = look()
  act(() => result.current.turn(true))
  await settle()

  act(() => settings.set({ appearance: 'dark' }))
  expect(result.current.on).toBe(true)
  act(() => settings.reset())
  expect(result.current.on).toBe(false)
})
