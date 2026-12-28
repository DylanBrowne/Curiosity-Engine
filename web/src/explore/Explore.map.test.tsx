import { StrictMode } from 'react'
import { act, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { createMemoryRouter } from 'react-router'
import { RouterProvider } from 'react-router/dom'
import { beforeAll, beforeEach, expect, test, vi } from 'vitest'
import { createMap } from '../map/create.ts'
import { routes } from '../routes.tsx'
import { mapStandIn } from '../test-standin-map.ts'
import { answer, card, cards, standIn } from '../test-standin.ts'
import { sets } from './sets.ts'

beforeAll(() => import('../map/MapView.tsx'))
beforeEach(() => {
  sets.clear()
  vi.mocked(createMap).mockReset()
})

const settle = () => act(async () => {})

async function open() {
  const router = createMemoryRouter(routes, { initialEntries: ['/'] })
  const view = render(
    <StrictMode>
      <RouterProvider router={router} />
    </StrictMode>,
  )
  await settle()
  await settle()
  return { router, unmount: view.unmount }
}

async function press(name: string | RegExp) {
  await userEvent.click(screen.getByRole('button', { name }))
  await settle()
}

const heading = () => screen.getByRole('heading', { level: 1 }).textContent
const listed = (number: number) => within(screen.getByRole('list')).getAllByRole('button')[number - 1]!
const mark = (name: string) => screen.getByRole('button', { name })
const marks = () => [...document.querySelectorAll('.mark')]
const sides = (url: URL) => ['west', 'south', 'east', 'north'].map((side) => Number(url.searchParams.get(side)))
const places = () => [
  card(1, { location: { lat: 47.6, lon: -122.33 } }),
  card(2, { location: { lat: 47.9, lon: -122.0 }, hook: null }),
]

test('one map, on downtown, with a numbered marker for each place', async () => {
  const map = mapStandIn()
  standIn(() => answer(places()))

  await open()

  const live = map.live()
  expect(live.options.label).toBe('Map of the places')
  expect(live.options.section.west).toBeCloseTo(-122.47, 2)
  expect(marks().map((one) => one.getAttribute('aria-label'))).toEqual(['1 Place 1', '2 Place 2, lesser known'])
  expect(mark('1 Place 1').getAttribute('aria-pressed')).toBe('true')
  expect(mark('1 Place 1').querySelector('.plate')!.textContent).toBe('1')
  expect(mark('2 Place 2, lesser known').querySelector('.plate')!.classList.contains('lesser')).toBe(true)
  expect(live.marks().map((one) => [one.point.lat, one.above])).toEqual([[47.6, true], [47.9, false]])
})

test('choosing on the map and in the list is one and the same', async () => {
  const map = mapStandIn()
  standIn(() => answer(places()))
  await open()

  await press('2 Place 2, lesser known')

  expect(heading()).toBe('Place 2')
  expect(listed(2).getAttribute('aria-pressed')).toBe('true')
  expect(mark('2 Place 2, lesser known').getAttribute('aria-pressed')).toBe('true')
  expect(document.activeElement).toBe(mark('2 Place 2, lesser known'))
  expect(map.live().marks().map((one) => one.above)).toEqual([false, true])

  await act(async () => listed(1).click())
  expect(mark('1 Place 1').getAttribute('aria-pressed')).toBe('true')
})

test('a choice moves the map only to a marker outside the free part', async () => {
  const map = mapStandIn()
  standIn(() => answer(places()))
  await open()
  const { handle } = map.live()
  handle.fit.mockClear()

  // Place 2 lies outside, place 1 inside.
  await press(/^2 Place 2, lesser/)
  expect(handle.fit).toHaveBeenCalled()
  const to = handle.fit.mock.lastCall![0]
  expect((to.west + to.east) / 2).toBeCloseTo(-122.0, 5)
  expect((to.south + to.north) / 2).toBeCloseTo(47.9, 5)
  expect(to.east - to.west).toBeCloseTo(0.1, 5)

  handle.fit.mockClear()
  await press('1 Place 1')
  expect(handle.fit).not.toHaveBeenCalled()
})

test('a marker reached by keyboard comes into sight', async () => {
  const map = mapStandIn()
  standIn(() => answer(places()))
  await open()
  const { handle } = map.live()
  handle.fit.mockClear()

  act(() => mark('2 Place 2, lesser known').focus())

  expect(handle.fit).toHaveBeenCalledTimes(1)
  expect(heading()).toBe('Place 1')
})

test('New places asks for the free part of the map and leaves the map where it is', async () => {
  const map = mapStandIn({ west: -122.3999, south: 47.5501, east: -122.3001, north: 47.6499 })
  const calls = standIn((_, n) => answer(cards(n * 8 + 1, 8)))
  await open()
  const { handle } = map.live()
  handle.fit.mockClear()

  await press('New places')

  expect(sides(calls[1]!.url)).toEqual([-122.4, 47.55, -122.3, 47.65])
  expect(heading()).toBe('Place 9')
  expect(marks()[0]!.getAttribute('aria-label')).toBe('1 Place 9')
  expect(handle.fit).not.toHaveBeenCalled()
  expect(handle.show).not.toHaveBeenCalled()
  expect(sets.newest()!.view).toEqual({ center: { lat: 47.6, lon: -122.35 }, zoom: 11 })
  expect(map.maps.filter((one) => one.handle.remove.mock.calls.length === 0)).toHaveLength(1)
})

test('the view is kept for the set that is shown, and going back takes it', async () => {
  const map = mapStandIn()
  standIn((_, n) => answer(cards(n * 8 + 1, 8)))
  const { router } = await open()
  const live = map.live()
  const first = sets.newest()!.id
  const entry = router.state.location.key
  const moved = { center: { lat: 47.7, lon: -122.2 }, zoom: 13 }

  act(() => live.options.onView!(moved))
  expect(sets.get(first)!.view).toEqual(moved)
  // Moving the map is no step and changes no place.
  expect(router.state.location.key).toBe(entry)
  await press('New places')
  act(() => live.options.onView!({ center: { lat: 47.5, lon: -122.4 }, zoom: 9 }))
  expect(sets.get(first)!.view).toEqual(moved)

  await act(() => router.navigate(-1))
  await settle()

  expect(live.handle.show).toHaveBeenLastCalledWith(moved)
})

test('a reload opens the map on the stored view', async () => {
  const map = mapStandIn()
  standIn(() => answer(cards(1, 8)))
  const first = await open()
  const moved = { center: { lat: 47.7, lon: -122.2 }, zoom: 13 }
  act(() => map.live().options.onView!(moved))
  first.unmount()

  await open()

  expect(map.live().options.view).toEqual(moved)
  expect(map.live().handle.fit).not.toHaveBeenCalled()
})

test('places from the whole region are all brought into the free part', async () => {
  const map = mapStandIn()
  standIn((_, n) => (n === 0 ? answer([], 0, 0) : answer(places())))
  await open()
  const { handle } = map.live()

  await press('Show the whole region')

  expect(handle.fit).toHaveBeenLastCalledWith({ west: -122.33, south: 47.6, east: -122.0, north: 47.9 })
})

test('the buttons of the map zoom, and the map says whose it is', async () => {
  const map = mapStandIn()
  standIn(() => answer(cards(1, 8)))
  await open()

  await press('Zoom in')
  await press('Zoom out')

  expect(map.live().handle.zoom.mock.calls).toEqual([[1], [-1]])
  const link = (name: string) => screen.getByRole('link', { name }).getAttribute('href')
  expect(link('OpenFreeMap')).toBe('https://openfreemap.org')
  expect(link('© OpenMapTiles')).toBe('https://www.openmaptiles.org/')
  expect(link('Data from OpenStreetMap')).toBe('https://www.openstreetmap.org/copyright')
})

test('leaving the screen removes the map', async () => {
  const map = mapStandIn()
  standIn(() => answer(cards(1, 8)))
  const { router } = await open()

  await act(() => router.navigate('/elsewhere'))
  await settle()

  expect(map.maps.length).toBeGreaterThan(0)
  for (const one of map.maps) expect(one.handle.remove).toHaveBeenCalledTimes(1)
})

test('without a map the places are in the list, and New places asks for the last part', async () => {
  vi.mocked(createMap).mockResolvedValue(null)
  const calls = standIn((_, n) => answer(cards(n * 8 + 1, 8)))

  await open()

  expect(screen.getByText('The map is missing. The places are in the list.', { selector: 'p' })).not.toBe(null)
  expect(document.querySelector('.explore')!.classList.contains('mapped')).toBe(false)
  expect(screen.queryByRole('button', { name: 'Zoom in' })).toBe(null)
  expect(marks()).toHaveLength(0)
  await press('New places')
  expect(calls[1]!.url.search.split('&exclude')[0]).toBe(calls[0]!.url.search.split('&exclude')[0])
  expect(heading()).toBe('Place 9')
})
