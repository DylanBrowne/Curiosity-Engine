import { act, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeAll, beforeEach, expect, test, vi } from 'vitest'
import { pages } from '../item/pages.ts'
import { go, neighbor, neighbors, openApp, page, settle, slowAfter, standIn } from '../test-standin.ts'
import { mapStandIn } from '../test-standin-map.ts'
import { createMap } from './create.ts'

beforeAll(() => import('./SmallMap.tsx'))
beforeEach(() => {
  pages.clear()
  vi.mocked(createMap).mockReset()
})

const near = [neighbor(2, { location: { lat: 47.61, lon: -122.34 } }), neighbor(3, { hook: null, location: { lat: 47.59, lon: -122.31 } })]
const all = { west: -122.34, south: 47.59, east: -122.31, north: 47.61 }

/** Opens the page of a place with two places nearby, and says when the box of its map has another size. */
async function show() {
  const resized: (() => void)[] = []
  vi.stubGlobal('ResizeObserver', class {
    constructor(callback: () => void) {
      resized.push(callback)
    }
    observe() {}
    disconnect() {}
  })
  const map = mapStandIn()
  const calls = standIn((url) => {
    if (url.pathname === '/api/v1/items/Q1') return page(1, { nearby: near, nearbyTotal: 20 })
    if (url.pathname === '/api/v1/items/Q1/nearby') return { places: neighbors(5, 1), remaining: 1, total: 20 }
    return page(9)
  })
  const router = await openApp()
  await settle()
  return { map, calls, router, resize: () => act(() => resized.forEach((again) => again())) }
}

const marks = () => [...document.querySelectorAll('.mark')]

test('the place with its name and the places nearby with the numbers of the list, none of them a button', async () => {
  const { map } = await show()

  expect(marks().map((one) => one.textContent)).toEqual(['1', '2', 'Place 1'])
  expect(marks().every((one) => one.closest('[aria-hidden="true"]') !== null)).toBe(true)
  expect(marks().some((one) => one.matches('button, [tabindex]') || one.querySelector('button, a, [tabindex]'))).toBe(false)
  expect(marks()[1]!.querySelector('.plate')!.classList.contains('lesser')).toBe(true)
  expect(map.live().marks().map((one) => [one.point.lat, one.above])).toEqual([[47.61, false], [47.59, false], [47.6, true]])
})

test('it moves with Ctrl or two fingers, has zoom buttons and its credit, and fits all places', async () => {
  const { map } = await show()
  const live = map.live()

  expect(live.options.cooperative).toBe(true)
  expect(live.options.label).toBe('Map of Place 1 and places nearby')
  expect(live.options.section).toEqual(all)
  expect(live.handle.pad.mock.calls.every(([, cooperative]) => cooperative)).toBe(true)
  expect(live.handle.fit).toHaveBeenLastCalledWith(all)
  await userEvent.click(screen.getByRole('button', { name: 'Zoom in' }))
  expect(live.handle.zoom).toHaveBeenCalledWith(1)
  expect(screen.getByRole('link', { name: 'Data from OpenStreetMap' })).not.toBe(null)
})

test('after other places nearby it shows them and fits all again, also if the reader had moved it', async () => {
  const { map } = await show()
  const live = map.live()
  act(() => live.options.onMoved!())
  live.handle.fit.mockClear()

  await userEvent.click(screen.getByRole('button', { name: 'Other places nearby' }))
  await settle()

  expect(marks().map((one) => one.textContent)).toEqual(['1', 'Place 1'])
  expect(live.handle.fit).toHaveBeenCalledTimes(1)
  expect(map.maps.filter((one) => one.handle.remove.mock.calls.length === 0)).toHaveLength(1)
})

test('after a new size it fits all places again, but not once the reader has moved it', async () => {
  const { map, resize } = await show()
  const live = map.live()
  live.handle.fit.mockClear()

  resize()
  expect(live.handle.fit).not.toHaveBeenCalled()

  map.size.width = 328
  resize()
  expect(live.handle.fit).toHaveBeenLastCalledWith(all)

  act(() => live.options.onMoved!())
  live.handle.fit.mockClear()
  live.handle.pad.mockClear()
  map.size.width = 700
  resize()

  expect(live.handle.pad).toHaveBeenCalledTimes(1)
  expect(live.handle.fit).not.toHaveBeenCalled()
})

test('a move that has not ended counts for a new size', async () => {
  const { map, resize } = await show()
  const live = map.live()
  live.handle.fit.mockClear()
  live.handle.unreported.mockReturnValue(true)

  map.size.width = 328
  resize()

  expect(live.handle.fit).not.toHaveBeenCalled()
})

test('leaving the page frees the map', async () => {
  const { map, router } = await show()
  const live = map.live()

  await go(router, '/nothing')

  expect(live.handle.remove).toHaveBeenCalledTimes(1)
})

const missing = () => screen.queryByText('The map is missing. The places are in the list.', { selector: 'p' })
const nearbyList = () => within(screen.getByRole('heading', { name: 'Nearby' }).closest('section')!).getAllByRole('listitem')

test.each([
  ['cannot be made', () => vi.mocked(createMap).mockResolvedValue(null)],
  ['breaks', () => vi.mocked(createMap).mockImplementation(() => {
    throw new Error('broken on purpose')
  })],
])('a map that %s leaves one line and the list', async (_, broken) => {
  broken()
  // React writes what a boundary has caught to the console.
  vi.spyOn(console, 'error').mockImplementation(() => undefined)
  standIn(() => page(1, { nearby: near }))

  await openApp()
  await settle()

  expect(missing()).not.toBe(null)
  expect(document.querySelector('.small-map')).toBe(null)
  expect(nearbyList()).toHaveLength(2)
})

test('a map whose data cannot be loaded goes away too', async () => {
  const { map } = await show()
  const live = map.live()

  act(() => live.options.onFail!())

  expect(missing()).not.toBe(null)
  expect(live.handle.remove).toHaveBeenCalledTimes(1)
})

test('without places nearby the line does not speak of a list', async () => {
  vi.mocked(createMap).mockResolvedValue(null)
  standIn(() => page(1))

  await openApp()
  await settle()

  expect(screen.queryByText('The map is missing.', { selector: 'p' })).not.toBe(null)
})

test('a sign of loading after 300 ms, until the map is there', async () => {
  vi.useFakeTimers()
  vi.mocked(createMap).mockReturnValue(new Promise(() => {}))
  standIn(() => page(1))
  await openApp()

  await act(() => vi.advanceTimersByTimeAsync(300))

  expect(screen.queryByText('Loading the map', { selector: 'p' })).not.toBe(null)
  vi.useRealTimers()
})

test('a place without places nearby is shown with what is around it, not as close as the map can go', async () => {
  const map = mapStandIn()
  standIn(() => page(1))

  await openApp()
  await settle()

  const { west, south, east, north } = map.live().options.section
  expect(north - south).toBeGreaterThan(0.01)
  expect(east - west).toBeGreaterThan(0.01)
  expect((north + south) / 2).toBeCloseTo(47.6, 2)
})

test('after the missing map is said, its sign of loading does not speak any more', async () => {
  vi.useFakeTimers()
  let fail = () => {}
  vi.mocked(createMap).mockImplementation(() => new Promise((resolve) => (fail = () => resolve(null))))
  standIn(() => page(1, { nearby: near, nearbyTotal: 2 }))
  await openApp()
  await settle()
  slowAfter('The map is missing. The places are in the list.')

  await act(async () => fail())

  expect(screen.getByRole('status').lastElementChild!.textContent).toBe('The map is missing. The places are in the list.')
  vi.useRealTimers()
})
