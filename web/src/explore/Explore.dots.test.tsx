import { act, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeAll, beforeEach, expect, test, vi } from 'vitest'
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
  settings.reset()
  vi.mocked(createMap).mockReset()
})

/** 20 suggested places. The first set has the places 1 to 8, the next one 9 to 16. */
const everywhere = { places: cards(1, 20).map(({ qid, location }) => ({ qid, ...location })) }
const FAILED = 'The other places could not be loaded'

/** `held` leaves the request for the positions open until the test answers it. */
function api({ held = false } = {}) {
  let given = 1
  return standIn((url) => {
    if (url.pathname.endsWith('/positions')) return held ? undefined : everywhere
    if (url.pathname.startsWith('/api/v1/items/')) return page(Number(url.pathname.split('Q')[1]))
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

test('a click on a dot opens its page, and back has the switch, the dots and the view as they were', async () => {
  const map = mapStandIn()
  const calls = api()
  const router = await openApp('/')
  await press(allPlaces())
  const view = { center: { lat: 47.61, lon: -122.34 }, zoom: 13, size: { width: 936, height: 612 }, moved: true }
  act(() => map.live().options.onView?.(view))

  act(() => map.live().options.onDot?.('Q12'))
  await settle()
  expect(router.state.location.pathname).toBe('/items/Q12')
  expect(screen.getByRole('heading', { level: 1 }).textContent).toBe('Place 12')

  await go(router, -1)
  expect(isOn()).toBe('true')
  // The opened one too: a dot does not change.
  expect(dotted(map)).toEqual(numbers(9, 20))
  expect(map.live().options.view).toMatchObject({ zoom: 13, center: view.center })
  expect(asked(calls)).toBe(1)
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
