import { act, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeAll, beforeEach, expect, test, vi } from 'vitest'
import { pages } from '../item/pages.ts'
import { createMap } from '../map/create.ts'
import { settings } from '../settings/settings.ts'
import { mapStandIn } from '../test-standin-map.ts'
import { answer, cards, go, lastSaid, openApp, page, settle, standIn } from '../test-standin.ts'
import { sets } from './sets.ts'

// jsdom lays out nothing, so the shore is never drawn here.
vi.mock('../map/Shore.tsx', () => ({ Shore: ({ children }: { children: React.ReactNode }) => children }))

beforeAll(() => import('../map/MapView.tsx'))
beforeEach(() => {
  sets.clear()
  pages.clear()
  settings.reset()
  vi.mocked(createMap).mockReset()
})

// The place of a dot lies outside the part that is free of buttons, where a place chosen in the list
// would be moved from.
const AT_THE_EDGE = { lat: 47.6, lon: -122.55 }
const onePage = (number: number) => page(number, number === 12 ? { location: AT_THE_EDGE } : {})
/** 20 suggested places. The first set has the places 1 to 8, the next one 9 to 16. */
const everywhere = { places: cards(1, 20).map(({ qid, location }) => ({ qid, ...(qid === 'Q12' ? AT_THE_EDGE : location) })) }
const FAILED = 'The other places could not be loaded'
const NOT_LOADED = 'This place could not be loaded'
const LOADING = 'Loading the place'

/** `held` leaves the request for the positions open until the test answers it, `pagesHeld` those for one place. */
function api({ held = false, pagesHeld = false } = {}) {
  let given = 1
  return standIn((url) => {
    if (url.pathname.endsWith('/positions')) return held ? undefined : everywhere
    if (url.pathname.startsWith('/api/v1/items/')) return pagesHeld ? undefined : onePage(Number(url.pathname.split('Q')[1]))
    given += 8
    return answer(cards(given - 8, 8))
  })
}

const asked = (calls: ReturnType<typeof standIn>) => calls.filter((call) => call.url.pathname.endsWith('/positions')).length
const allPlaces = () => screen.getByRole('switch', { name: 'All places' })
const isOn = () => allPlaces().getAttribute('aria-checked')
async function press(element: HTMLElement) {
  await userEvent.click(element)
  await settle()
}
const pagesAsked = (calls: ReturnType<typeof standIn>) =>
  calls.map((call) => call.url.pathname).filter((path) => path.startsWith('/api/v1/items/')).map((path) => path.split('/').at(-1))
async function clickDot(map: ReturnType<typeof mapStandIn>, number: number) {
  act(() => map.live().options.onDot?.(`Q${number}`))
  await settle()
}
const title = () => screen.getByRole('heading', { level: 1 }).textContent
const inList = (name: string) => within(screen.getByRole('region', { name: 'The places' })).getByRole('button', { name: new RegExp(`${name}$`) })
/** The signs on the map by their names, and everything that is chosen, on the map and in the list. */
const signs = () => [...document.querySelectorAll('.mark')].map((mark) => mark.getAttribute('aria-label'))
const pressed = () => screen.getAllByRole('button', { pressed: true }).map((one) => one.getAttribute('aria-label') ?? one.textContent)
/** The numbers of the places that have a dot on the map that is there now. */
const dotted = (map: ReturnType<typeof mapStandIn>) =>
  (map.live().handle.dots.mock.lastCall?.[0] ?? []).map((dot) => Number(dot.qid.slice(1)))
const numbers = (from: number, to: number) => Array.from({ length: to - from + 1 }, (_, i) => from + i)

test('the switch is off at first, and nothing is asked for it', async () => {
  const map = mapStandIn()
  const calls = api()

  await openApp('/')

  expect(isOn()).toBe('false')
  expect(asked(calls)).toBe(0)
  expect(dotted(map)).toEqual([])
})

test('turned on, every other place has a dot and none of the 8 does; turned off, they go', async () => {
  const map = mapStandIn()
  const calls = api()
  await openApp('/')

  await press(allPlaces())
  expect(isOn()).toBe('true')
  expect(dotted(map)).toEqual(numbers(9, 20))

  await press(allPlaces())
  expect(isOn()).toBe('false')
  expect(dotted(map)).toEqual([])
  await press(allPlaces())
  expect(dotted(map)).toEqual(numbers(9, 20))
  expect(asked(calls)).toBe(1)
})

test('with new places the dots are those of all the others', async () => {
  const map = mapStandIn()
  api()
  await openApp('/')
  await press(allPlaces())

  await press(screen.getByRole('button', { name: 'Search this area' }))

  expect(dotted(map)).toEqual([...numbers(1, 8), ...numbers(17, 20)])
})

test('a click on a dot shows its place beside the map like one of the 8, and the map stays', async () => {
  const map = mapStandIn()
  const calls = api()
  const router = await openApp('/')
  await press(allPlaces())
  const { fit, show } = map.live().handle
  const moves = () => fit.mock.calls.length + show.mock.calls.length
  const before = moves()

  await clickDot(map, 12)

  expect(router.state.location.pathname).toBe('/')
  expect(title()).toBe('Place 12')
  const panel = within(screen.getByRole('region', { name: 'The chosen place' }))
  expect(panel.getByText('Reason 12.')).toBeTruthy()
  expect(panel.getByRole('link', { name: 'Open' }).getAttribute('href')).toBe('/items/Q12')
  expect(document.querySelector<HTMLImageElement>('.photo img')?.src).toContain('12-small.jpg')
  expect(lastSaid()?.textContent).toBe('Place 12 is chosen')
  // Its sign has no number, as it is none of the 8. They stay, and none of them is chosen.
  expect(signs()).toEqual([...numbers(1, 8).map((one) => `${one} Place ${one}`), 'Place 12'])
  expect(pressed()).toEqual(['Place 12'])
  expect(dotted(map)).toEqual([...numbers(9, 11), ...numbers(13, 20)])
  expect(pagesAsked(calls)).toEqual(['Q12'])
  expect(moves()).toBe(before)
})

test('on a screen of another size the map still shows the place of the dot, beside the part that was asked for', async () => {
  const map = mapStandIn()
  api()
  const router = await openApp('/')
  await press(allPlaces())
  const asked = sets.lastShown()!.section!
  act(() => map.live().options.onView?.({ center: { lat: 47.6, lon: -122.3 }, zoom: 11, size: { ...map.size }, moved: false }))
  await clickDot(map, 12)

  await go(router, '/about')
  map.size.width = 500
  await go(router, -1)

  expect(title()).toBe('Place 12')
  expect(map.live().handle.fit.mock.lastCall).toEqual([{ ...asked, west: AT_THE_EDGE.lon }])
})

test('the dots are drawn anew for another place only, not for another view or choice', async () => {
  const map = mapStandIn()
  api()
  await openApp('/')
  await press(allPlaces())
  const drawn = () => map.live().handle.dots.mock.calls.length
  const before = drawn()

  act(() => map.live().options.onView?.({ center: { lat: 47.61, lon: -122.34 }, zoom: 13, moved: true }))
  await press(inList('Place 3'))
  await press(inList('Place 4'))
  expect(drawn()).toBe(before)
  await clickDot(map, 12)
  expect(drawn()).toBe(before + 1)
})

test('with another choice the place is the same dot as before', async () => {
  const map = mapStandIn()
  api()
  await openApp('/')
  await press(allPlaces())

  await clickDot(map, 12)
  await clickDot(map, 15)
  expect(signs().at(-1)).toBe('Place 15')
  expect(dotted(map)).toEqual([...numbers(9, 14), ...numbers(16, 20)])

  await press(inList('Place 3'))
  expect(title()).toBe('Place 3')
  expect(signs()).toEqual(numbers(1, 8).map((one) => `${one} Place ${one}`))
  expect(dotted(map)).toEqual(numbers(9, 20))
})

test('from its page one comes back to the place beside the map, the switch, the dots and the view', async () => {
  const map = mapStandIn()
  const calls = api()
  const router = await openApp('/')
  await press(allPlaces())
  const view = { center: { lat: 47.61, lon: -122.34 }, zoom: 13, size: { width: 936, height: 612 }, moved: true }
  act(() => map.live().options.onView?.(view))
  await clickDot(map, 12)

  await press(screen.getByRole('link', { name: 'Open' }))
  expect(router.state.location.pathname).toBe('/items/Q12')
  await go(router, -1)

  expect(title()).toBe('Place 12')
  expect(pressed()).toEqual(['Place 12'])
  expect(isOn()).toBe('true')
  expect(dotted(map)).toEqual([...numbers(9, 11), ...numbers(13, 20)])
  expect(map.live().options.view).toMatchObject({ zoom: 13, center: view.center })
  expect(asked(calls)).toBe(1)
  // Once for the map and once for the page.
  expect(pagesAsked(calls)).toEqual(['Q12', 'Q12'])

  // The page is held now, so the next click on the dot needs no request.
  await press(inList('Place 1'))
  await clickDot(map, 12)
  expect(title()).toBe('Place 12')
  expect(pagesAsked(calls)).toEqual(['Q12', 'Q12'])
})

test('"Search this area" takes the place of a dot away too, and does not bring it at once', async () => {
  const map = mapStandIn()
  const calls = api()
  await openApp('/')
  await press(allPlaces())
  await clickDot(map, 20)

  await press(screen.getByRole('button', { name: 'Search this area' }))

  expect(title()).toBe('Place 9')
  expect(signs()).toHaveLength(8)
  expect(dotted(map)).toEqual([...numbers(1, 8), ...numbers(17, 20)])
  expect(calls.at(-1)!.url.searchParams.get('exclude')?.split(',')).toContain('Q20')
})

test('with the switch off, the place that was chosen stays', async () => {
  const map = mapStandIn()
  api()
  await openApp('/')
  await press(allPlaces())
  await clickDot(map, 12)

  await press(allPlaces())

  expect(title()).toBe('Place 12')
  expect(signs().at(-1)).toBe('Place 12')
  expect(dotted(map)).toEqual([])
})

test('a place that cannot be loaded: the chosen one stays, a sentence says so, and a click tries again', async () => {
  const map = mapStandIn()
  const calls = api({ pagesHeld: true })
  await openApp('/')
  await press(allPlaces())

  await clickDot(map, 12)
  calls.at(-1)!.answer(503)
  await settle()
  expect(title()).toBe('Place 1')
  expect(screen.getByText(NOT_LOADED, { selector: '.reading p' })).toBeTruthy()
  expect(lastSaid()?.textContent).toBe(NOT_LOADED)
  expect(dotted(map)).toEqual(numbers(9, 20))

  await clickDot(map, 12)
  expect(screen.queryByText(NOT_LOADED, { selector: '.reading p' })).toBeNull()
  calls.at(-1)!.answer(page(12))
  await settle()
  expect(title()).toBe('Place 12')
})

test.each([
  ['another place of the 8', async () => press(inList('Place 2')), 'Place 2'],
  ['the switch turned off', async () => press(allPlaces()), 'Place 1'],
])('what is chosen while a dot is waited for wins: %s', async (_, choose, chosen) => {
  const map = mapStandIn()
  const calls = api({ pagesHeld: true })
  await openApp('/')
  await press(allPlaces())
  await clickDot(map, 12)
  const waiting = calls.at(-1)!

  await choose()
  waiting.answer(page(12))
  await settle()

  expect(title()).toBe(chosen)
  expect(signs()).toHaveLength(8)
  expect(screen.queryByText(NOT_LOADED, { selector: '.reading p' })).toBeNull()
})

test('of two dots the one that was clicked last is shown, and a double click asks once', async () => {
  const map = mapStandIn()
  const calls = api({ pagesHeld: true })
  await openApp('/')
  await press(allPlaces())
  await clickDot(map, 12)
  const first = calls.at(-1)!
  await clickDot(map, 15)
  await clickDot(map, 15)
  expect(pagesAsked(calls)).toEqual(['Q12', 'Q15'])

  calls.at(-1)!.answer(page(15))
  first.answer(page(12))
  await settle()

  expect(title()).toBe('Place 15')
})

test('a slow answer has the sign of loading, above the place that is still there', async () => {
  const map = mapStandIn()
  const calls = api({ pagesHeld: true })
  await openApp('/')
  await press(allPlaces())

  await clickDot(map, 12)
  expect(screen.queryByText(LOADING, { selector: '.reading p' })).toBeNull()
  expect(await screen.findByText(LOADING, { selector: '.reading p' })).toBeTruthy()
  expect(title()).toBe('Place 1')
  calls.at(-1)!.answer(page(12))
  await settle()
  expect(screen.queryByText(LOADING, { selector: '.reading p' })).toBeNull()
})

test('positions that cannot be loaded: the switch goes back, a sentence says so, and a click tries again', async () => {
  const map = mapStandIn()
  const calls = api({ held: true })
  await openApp('/')

  await press(allPlaces())
  expect(allPlaces().getAttribute('aria-busy')).toBe('true')
  calls.at(-1)!.answer(503)
  await settle()
  expect(isOn()).toBe('false')
  expect(allPlaces().getAttribute('aria-busy')).toBe('false')
  // Beside the map: on it, a sentence lifts the buttons, and they would hide signs.
  expect(screen.getByText(FAILED, { selector: '.explore p' }).closest('.reading')).not.toBeNull()
  expect(lastSaid()?.textContent).toBe(FAILED)

  await press(allPlaces())
  expect(screen.queryByText(FAILED, { selector: '.explore p' })).toBeNull()
  calls.at(-1)!.answer(everywhere)
  await settle()
  expect(isOn()).toBe('true')
  expect(dotted(map)).toEqual(numbers(9, 20))
})

test('without a map there is no switch, and nothing is asked for it even if it is on', async () => {
  const map = mapStandIn()
  const calls = api()
  const router = await openApp('/')
  await press(allPlaces())
  await go(router, '/about')
  expect(asked(calls)).toBe(1)
  expect(map.maps.length).toBeGreaterThan(0)

  vi.mocked(createMap).mockResolvedValue(null)
  await go(router, '/')

  expect(screen.queryByRole('switch')).toBeNull()
  expect(screen.getByRole('button', { name: 'New places' })).toBeTruthy()
  expect(asked(calls)).toBe(1)
})

test('on a wide screen the switch stands on the map, but not in the row of the other buttons, which would break', async () => {
  mapStandIn()
  api()
  await openApp('/')
  const offers = document.querySelector<HTMLElement>('.offers')!
  expect(within(offers).getAllByRole('button').map((one) => one.textContent)).toEqual(['Search this area', 'See what\u2019s around you'])
  expect(within(offers).queryByRole('switch')).toBeNull()
  expect(allPlaces().parentElement).toBe(document.querySelector('.stage'))
  expect(document.querySelector('.below')).toBeNull()
})

test('on a phone the switch stands below the map, where it can hide no sign', async () => {
  vi.stubGlobal('matchMedia', (query: string) => ({
    matches: query.includes('max-width'), addEventListener: () => undefined, removeEventListener: () => undefined,
  }))
  mapStandIn()
  api()
  await openApp('/')

  expect(allPlaces().closest('.below')).not.toBeNull()
  expect(allPlaces().closest('.stage')).toBeNull()
})
