import { StrictMode } from 'react'
import { act, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { createMemoryRouter } from 'react-router'
import { RouterProvider } from 'react-router/dom'
import { beforeAll, beforeEach, expect, test, vi } from 'vitest'
import { around } from '../geo.ts'
import { createMap } from '../map/create.ts'
import { routes } from '../routes.tsx'
import { mapStandIn } from '../test-standin-map.ts'
import type { Reach } from '../map/Shore.tsx'
import { answer, card, cards, page, slowAfter, standIn } from '../test-standin.ts'
import { sets } from './sets.ts'

// jsdom lays out nothing, so the shore is never drawn here. A test says when the screen has another size.
const shore = vi.hoisted(() => ({ resized: () => undefined as void, broken: false }))
vi.mock('../map/Shore.tsx', () => ({
  Shore: ({ children, onReach }: { children: React.ReactNode; onReach: (reach: Reach, width: number) => void }) => {
    if (shore.broken) throw new Error('broken on purpose')
    shore.resized = () => onReach({ low: 190, widest: 222, foot: 0 }, 900)
    return children
  },
}))

beforeAll(() => import('../map/MapView.tsx'))
beforeEach(() => {
  sets.clear()
  vi.mocked(createMap).mockReset()
  shore.broken = false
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

test('Search this area asks for the free part of the map and leaves the map where it is', async () => {
  const map = mapStandIn({ west: -122.3999, south: 47.5501, east: -122.3001, north: 47.6499 })
  const calls = standIn((_, n) => answer(cards(n * 8 + 1, 8)))
  await open()
  const { handle } = map.live()
  handle.fit.mockClear()

  await press('Search this area')

  expect(sides(calls[1]!.url)).toEqual([-122.4, 47.55, -122.3, 47.65])
  expect(heading()).toBe('Place 9')
  expect(marks()[0]!.getAttribute('aria-label')).toBe('1 Place 9')
  expect(handle.fit).not.toHaveBeenCalled()
  expect(handle.show).not.toHaveBeenCalled()
  expect(sets.lastShown()!.view).toEqual({ center: { lat: 47.6, lon: -122.35 }, zoom: 11, size: { width: 936, height: 612 }, moved: false })
  // Whatever move still ran is not for the new set.
  expect(handle.stay).toHaveBeenCalled()
  expect(map.maps.filter((one) => one.handle.remove.mock.calls.length === 0)).toHaveLength(1)
})

test('the view is kept for the set that is shown, and going back takes it', async () => {
  const map = mapStandIn()
  standIn((_, n) => answer(cards(n * 8 + 1, 8)))
  const { router } = await open()
  const live = map.live()
  const first = sets.lastShown()!.id
  const entry = router.state.location.key
  const moved = { center: { lat: 47.7, lon: -122.2 }, zoom: 13, size: { width: 936, height: 612 }, moved: true }

  act(() => live.options.onView!(moved))
  expect(sets.get(first)!.view).toEqual(moved)
  // Moving the map is no step and changes no place.
  expect(router.state.location.key).toBe(entry)
  await press('Search this area')
  act(() => live.options.onView!({ center: { lat: 47.5, lon: -122.4 }, zoom: 9 }))
  expect(sets.get(first)!.view).toEqual(moved)

  await act(() => router.navigate(-1))
  await settle()

  expect(live.handle.show).toHaveBeenLastCalledWith(moved, false)
})

test('a reload opens the map on the stored view', async () => {
  const map = mapStandIn()
  standIn(() => answer(cards(1, 8)))
  const first = await open()
  const moved = { center: { lat: 47.7, lon: -122.2 }, zoom: 13, size: { width: 936, height: 612 }, moved: true }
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

const BOUNDS = { west: -122.33, south: 47.6, east: -122.0, north: 47.9 }
const view = (moved: boolean) => ({ center: { lat: 47.7, lon: -122.2 }, zoom: 13, size: { width: 936, height: 612 }, moved })

async function openPlaces() {
  const map = mapStandIn()
  standIn((url) => (url.pathname.endsWith('/suggestions') ? answer(places()) : page(1)))
  const screen_ = await open()
  const live = map.live()
  live.handle.fit.mockClear()
  return { map, live, ...screen_ }
}

function resize(box: { width: number; height: number }, width: number, height: number) {
  box.width = width
  box.height = height
  act(() => shore.resized())
}

test('another size, and the reader has not moved the map: the set fits again', async () => {
  const { map, live } = await openPlaces()

  resize(map.size, 700, 900)

  expect(live.handle.fit.mock.calls).toEqual([[live.options.section]])
})

test('a size that hardly differs moves nothing', async () => {
  const { map, live } = await openPlaces()

  resize(map.size, 921, 650)

  expect(live.handle.fit).not.toHaveBeenCalled()
})

test('another size after the reader moved: only a covered chosen place comes into sight', async () => {
  const { map, live } = await openPlaces()
  act(() => live.options.onView!(view(true)))

  // The chosen place 1 is in the free part.
  resize(map.size, 700, 900)
  expect(live.handle.fit).not.toHaveBeenCalled()
  expect(sets.lastShown()!.view).toMatchObject({ size: { width: 700, height: 900 }, moved: true })

  await press(/^2 Place 2, lesser/)
  live.handle.fit.mockClear()
  resize(map.size, 936, 612)
  expect(live.handle.fit).toHaveBeenCalledTimes(1)
  expect(live.handle.fit.mock.lastCall![0]).not.toEqual(BOUNDS)
})

test.each([
  ['not moved', false, [[BOUNDS]]],
  ['moved', true, []],
])('a reload at another size, %s', async (_, moved, fits) => {
  const first = await openPlaces()
  act(() => first.live.options.onView!(view(moved)))
  first.unmount()
  first.map.size.width = 700

  await open()

  const asked = sets.lastShown()!.section
  expect(first.map.live().handle.fit.mock.calls).toEqual(fits.length ? [[asked]] : [])
})

test.each([
  ['not moved', false],
  ['moved', true],
])('back at another size, %s', async (_, moved) => {
  const map = mapStandIn()
  standIn((_url, n) => answer(n === 0 ? places() : cards(9, 8)))
  const { router } = await open()
  const live = map.live()
  act(() => live.options.onView!(view(moved)))
  await press('Search this area')
  live.handle.fit.mockClear()
  map.size.width = 700

  await act(() => router.navigate(-1))
  await settle()

  if (moved) {
    // At once, so that what is covered can be told right away.
    expect(live.handle.show).toHaveBeenLastCalledWith(view(true), true)
    expect(live.handle.fit).not.toHaveBeenCalled()
  } else {
    expect(live.handle.show).not.toHaveBeenCalled()
    expect(live.handle.fit.mock.calls).toEqual([[live.options.section]])
  }
})

test('a view that was stored without a size is shown as it is', async () => {
  const map = mapStandIn()
  standIn((_url, n) => answer(cards(n * 8 + 1, 8)))
  const { router } = await open()
  const live = map.live()
  const old = { center: { lat: 47.7, lon: -122.2 }, zoom: 13 }
  sets.look(sets.lastShown()!.id, old)
  await press('Search this area')
  map.size.width = 400

  await act(() => router.navigate(-1))
  await settle()

  expect(live.handle.show).toHaveBeenLastCalledWith(old, false)
})

test('Search this area comes before the credit for the keyboard', async () => {
  await openPlaces()

  const button = screen.getByRole('button', { name: 'Search this area' })
  const credit = screen.getByRole('link', { name: 'OpenFreeMap' })

  expect(button.compareDocumentPosition(credit) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy()
})

test('leaving before the map is there stops it from being built', async () => {
  vi.mocked(createMap).mockImplementation(() => new Promise(() => {}))
  standIn(() => answer(cards(1, 8)))
  const { router } = await open()
  await settle()

  await act(() => router.navigate('/elsewhere'))

  const signals = vi.mocked(createMap).mock.calls.map(([, options]) => options.signal!)
  expect(signals.length).toBeGreaterThan(0)
  expect(signals.every((signal) => signal.aborted)).toBe(true)
})

// Both cards of `cards` lie at 47.6, -122.33.
const AWAY = { west: -122.2, south: 47.7, east: -122.1, north: 47.8 }

test('a set that comes shows all its places: the map fits what was asked if one is out of sight', async () => {
  const map = mapStandIn()
  const calls = standIn((_, n) => (n === 0 ? answer(cards(1, 8)) : undefined))
  await open()
  const { handle } = map.live()
  handle.fit.mockClear()
  await press('Search this area')
  const asked = map.live().handle.section.mock.results.at(-1)!.value

  // The reader moves on while the answer is on its way.
  map.see(AWAY)
  calls[1]!.answer(answer(cards(9, 8)))
  await settle()

  expect(handle.fit.mock.calls).toEqual([[asked]])
})

test('a set that was asked for before the reader moved on, after a failure', async () => {
  const map = mapStandIn()
  standIn((_, n) => (n === 1 ? 503 : answer(cards(n * 8 + 1, 8))))
  await open()
  const { handle } = map.live()
  handle.fit.mockClear()
  await press('Search this area')
  const asked = handle.section.mock.results.at(-1)!.value

  map.see(AWAY)
  await press('Try again')

  expect(handle.fit.mock.calls).toEqual([[asked]])
})

test('what the API got by rounding counts as in sight', async () => {
  // The place lies just outside the part, inside what was asked.
  const map = mapStandIn({ west: -122.3299, south: 47.55, east: -122.3, north: 47.65 })
  standIn((_, n) => answer(cards(n * 8 + 1, 8)))
  await open()
  const { handle } = map.live()
  handle.fit.mockClear()

  await press('Search this area')

  expect(handle.fit).not.toHaveBeenCalled()
})

test('a move of the reader that ends without a view counts too', async () => {
  const { map, live } = await openPlaces()

  act(() => live.options.onMoved!())
  resize(map.size, 700, 900)

  expect(live.handle.fit).not.toHaveBeenCalled()
})

test('a step without a set shows the set last shown', async () => {
  mapStandIn()
  standIn((_, n) => answer(cards(n * 8 + 1, 8)))
  const { router } = await open()
  await press('Search this area')
  await press('Search this area')
  await act(() => router.navigate(-1))
  await settle()
  expect(heading()).toBe('Place 9')

  await userEvent.click(screen.getByRole('link', { name: 'Explore' }))
  await settle()

  expect(heading()).toBe('Place 9')
})

const loading = () => screen.queryByText('Loading the map', { selector: 'p' })

test('says that the map is loading, after 300 ms and until it is ready', async () => {
  vi.useFakeTimers()
  const map = mapStandIn()
  let ready = () => {}
  const stand = vi.mocked(createMap).getMockImplementation()!
  vi.mocked(createMap).mockImplementation((box, options) => {
    const made = stand(box, options)
    return new Promise((done) => {
      ready = () => void made.then(done)
    })
  })
  standIn(() => answer(cards(1, 8)))
  await open()
  expect(loading()).toBe(null)

  act(() => vi.advanceTimersByTime(300))
  expect(loading()).not.toBe(null)

  ready()
  await settle()
  expect(loading()).toBe(null)
  expect(map.maps.length).toBeGreaterThan(0)
  vi.useRealTimers()
})

test('with neither API nor map, no list is promised', async () => {
  mapStandIn()
  vi.mocked(createMap).mockResolvedValue(null)
  standIn(() => 503)

  await open()

  expect(screen.getByText('The map is missing.', { selector: 'p' })).not.toBe(null)
  const said = [...screen.getByRole('status').children].map((one) => one.textContent)
  expect(said).toContain('The map is missing.')
  expect(said).toContain('This could not be loaded')
})

test('map data that fails leaves the layout without a map', async () => {
  const { live } = await openPlaces()

  act(() => live.options.onFail!())

  expect(screen.getByText('The map is missing. The places are in the list.', { selector: 'p' })).not.toBe(null)
  expect(marks()).toHaveLength(0)
})

test('an error inside the map leaves the rest of the screen', async () => {
  vi.spyOn(console, 'error').mockImplementation(() => undefined)
  mapStandIn()
  shore.broken = true
  standIn(() => answer(cards(1, 8)))

  await open()

  expect(screen.queryByText('Something went wrong')).toBe(null)
  expect(heading()).toBe('Place 1')
  expect(screen.getByText('The map is missing. The places are in the list.', { selector: 'p' })).not.toBe(null)
  vi.restoreAllMocks()
})

test('a change of size right after a drag: the move of the reader ends first and counts', async () => {
  const { map, live } = await openPlaces()
  // The glide after the drag still runs. Ending it tells that the reader moved the map.
  live.handle.stay.mockImplementation(() => live.options.onMoved!())
  live.handle.stay.mockClear()

  resize(map.size, 700, 900)

  expect(live.handle.fit).not.toHaveBeenCalled()
  expect(sets.lastShown()!.view).toMatchObject({ size: { width: 700, height: 900 }, moved: true })
})

test('a held drag that a new size ends stays the view of the reader, also after Open', async () => {
  const { map, live } = await openPlaces()
  const id = sets.lastShown()!.id
  // As create.ts does: ending the held drag tells of the move, and then nothing is left to tell.
  live.handle.unreported.mockReturnValue(true)
  live.handle.stay.mockImplementation(() => {
    live.handle.unreported.mockReturnValue(false)
    live.options.onMoved!()
  })
  live.handle.view.mockReturnValue(view(true))
  live.handle.fit.mockClear()

  resize(map.size, 700, 900)
  await userEvent.click(screen.getByRole('link', { name: 'Open' }))
  await settle()

  expect(live.handle.fit).not.toHaveBeenCalled()
  expect(sets.get(id)!.view).toEqual(view(true))
})

test('a size that hardly differs ends no move', async () => {
  const { map, live } = await openPlaces()
  live.handle.stay.mockClear()

  resize(map.size, 921, 650)

  expect(live.handle.stay).not.toHaveBeenCalled()
})

test('Open in the middle of a drag keeps what the reader sees', async () => {
  const { live } = await openPlaces()
  const id = sets.lastShown()!.id
  const before = sets.get(id)!.view
  // A drag that was let go outside the map: the map has moved and has not said so.
  live.handle.unreported.mockReturnValue(true)
  live.handle.view.mockReturnValue(view(true))

  await userEvent.click(screen.getByRole('link', { name: 'Open' }))
  await settle()

  expect(before).not.toEqual(view(true))
  expect(sets.get(id)!.view).toEqual(view(true))
})

test('Open while the app glides keeps the view that was stored', async () => {
  const { live } = await openPlaces()
  const id = sets.lastShown()!.id
  const before = sets.get(id)!.view
  live.handle.view.mockReturnValue(view(true))

  await userEvent.click(screen.getByRole('link', { name: 'Open' }))
  await settle()

  expect(live.handle.remove).toHaveBeenCalled()
  expect(sets.get(id)!.view).toEqual(before)
})

test('a map that opens to show a place starts around it and does not travel there from downtown', async () => {
  const map = mapStandIn()
  const at = { lat: 47.7, lon: -122.2 }
  const calls = standIn()
  const router = createMemoryRouter(routes, { initialEntries: [{ pathname: '/', state: { show: { qid: 'Q1', at } } }] })
  render(<RouterProvider router={router} />)
  await settle()
  await settle()

  expect(map.live().options.section).toEqual(around(at))

  calls[0]!.answer(answer([card(1, { location: at })], 0, 1))
  await settle()
  // The same part again, with which the map has nowhere to go.
  expect(map.live().handle.fit.mock.calls).toEqual([[around(at)]])
})

test('without a map, a step that shows a place promises no list while there is none', async () => {
  vi.mocked(createMap).mockResolvedValue(null)
  sets.add({ id: 'before', places: places(), selected: 'Q1', section: null, view: null, notice: null })
  standIn(() => undefined)
  const state = { show: { qid: 'Q42', at: { lat: 47.7, lon: -122.2 } } }
  const router = createMemoryRouter(routes, { initialEntries: [{ pathname: '/', state }] })
  render(<RouterProvider router={router} />)
  await settle()
  await settle()

  const said = [...screen.getByRole('status').children].map((one) => one.textContent)
  expect(said.filter((one) => one.startsWith('The map is missing.')).at(-1)).toBe('The map is missing.')
})

test('after the missing map is said, its sign of loading does not speak any more', async () => {
  vi.useFakeTimers()
  let fail = () => {}
  vi.mocked(createMap).mockImplementation(() => new Promise((resolve) => (fail = () => resolve(null))))
  standIn(() => answer(cards(1, 8)))
  await open()
  slowAfter('The map is missing. The places are in the list.')

  await act(async () => fail())

  expect(screen.getByRole('status').lastElementChild!.textContent).toBe('The map is missing. The places are in the list.')
  vi.useRealTimers()
})

test('the name of a marker holds what its button shows and what stands over it', async () => {
  mapStandIn()
  standIn(() => answer(places()))

  await open()

  expect(marks()).toHaveLength(2)
  for (const one of marks()) {
    const name = one.getAttribute('aria-label')!
    // As a checker reads it: the texts inside, with nothing between them.
    expect(name).toContain(one.textContent)
    // The name tag that shows over the sign stands beside the button.
    expect(name).toContain(one.nextElementSibling!.textContent)
  }
})

/** A map that is `map` pixels high in a window of `window` pixels. */
function tall(map: number, window: number) {
  vi.spyOn(HTMLElement.prototype, 'clientHeight', 'get').mockImplementation(function (this: HTMLElement) {
    return this.classList.contains('map-ground') ? map : 0
  })
  vi.stubGlobal('innerHeight', window)
}

test.each([
  ['a phone held sideways', 640, 390, true],
  ['a map as high as the window', 600, 600, true],
  ['a low desktop window', 556, 600, false],
  ['a high window', 612, 900, false],
])('%s: the map takes two fingers, or Ctrl, only if it leaves the page hardly any room', async (_, map, window, two) => {
  tall(map, window)
  const maps = mapStandIn()
  standIn(() => answer(places()))

  await open()

  expect(maps.live().options.cooperative).toBe(two)
  expect(maps.live().handle.pad.mock.calls.length).toBeGreaterThan(0)
  expect(maps.live().handle.pad.mock.calls.every(([, cooperative]) => cooperative === two)).toBe(true)
  vi.restoreAllMocks()
})

test('a window that gets lower asks for two fingers from then on', async () => {
  tall(612, 900)
  const maps = mapStandIn()
  standIn(() => answer(places()))
  await open()

  vi.stubGlobal('innerHeight', 390)
  act(() => void window.dispatchEvent(new Event('resize')))

  expect(maps.live().handle.pad).toHaveBeenLastCalledWith(expect.anything(), true)
  vi.restoreAllMocks()
})
