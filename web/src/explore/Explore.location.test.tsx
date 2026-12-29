import { act, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeAll, beforeEach, expect, test, vi } from 'vitest'
import { around, DOWNTOWN } from '../geo.ts'
import { createMap } from '../map/create.ts'
import { pages } from '../item/pages.ts'
import { settings } from '../settings/settings.ts'
import { locationStandIn } from '../test-standin-location.ts'
import { mapStandIn } from '../test-standin-map.ts'
import { answer, cards, go, mixed, openApp, settle, standIn } from '../test-standin.ts'
import { forgetPosition } from './locate.ts'
import { sets } from './sets.ts'

beforeAll(() => import('../map/MapView.tsx'))
beforeEach(() => {
  sets.clear()
  pages.clear()
  localStorage.clear()
  settings.reset()
  forgetPosition()
  vi.mocked(createMap).mockReset()
  vi.mocked(createMap).mockImplementation(() => new Promise(() => {}))
})
afterEach(() => vi.useRealTimers())

const HERE = { lat: 47.652137, lon: -122.350418 }
const see = () => screen.getByRole('button', { name: 'See what’s around you' })
const noSee = () => screen.queryByRole('button', { name: 'See what’s around you' })
const search = () => screen.getByRole('button', { name: 'Search this area' })
const click = async (target: Element) => {
  await userEvent.click(target)
  await settle()
}
const heading = () => screen.getByRole('heading', { level: 1 }).textContent
const text = () => document.querySelector('main')!.textContent!
// Not the copy that is read out.
const sentence = (words: string) => screen.getByText(words, { selector: 'p' })
const has = (words: string) => screen.queryByText(words, { selector: 'p' }) !== null
const asked = (calls: ReturnType<typeof standIn>, number: number) =>
  ['west', 'south', 'east', 'north'].map((side) => Number(calls[number]!.url.searchParams.get(side)))
const sidesOf = (at: { lat: number; lon: number }) => Object.values(around(at))
const world = () => standIn((_, n) => answer(cards(n * 8 + 1, 8)))

const OFFER = 'Your browser asks first. Our server gets the area around you, never the exact spot.'
const OPENS_HERE = 'From now on the app opens at your location. You can change this in Settings'

test('the offer asks nothing until it is taken', async () => {
  const browser = locationStandIn('prompt')
  const calls = world()

  await openApp('/')

  expect(see()).toBeTruthy()
  expect(has(OFFER)).toBe(true)
  expect(browser.asked).toHaveLength(0)
  expect(asked(calls, 0)).toEqual(sidesOf(DOWNTOWN))
})

test('neverAsksWithoutAClick: "always" without a granted permission opens downtown', async () => {
  settings.set({ location: 'always' })
  const browser = locationStandIn('prompt')
  const calls = world()

  await openApp('/')

  expect(browser.asked).toHaveLength(0)
  expect(calls).toHaveLength(1)
  expect(asked(calls, 0)).toEqual(sidesOf(DOWNTOWN))
})

test('aYesOpensThereFromThenOn: the first one changes the setting and says so', async () => {
  const browser = locationStandIn('prompt')
  const calls = world()
  await openApp('/')

  await click(see())
  await browser.come(HERE.lat, HERE.lon)
  await settle()

  expect(asked(calls, 1)).toEqual(sidesOf(HERE))
  expect(heading()).toBe('Place 9')
  expect(settings.get().location).toBe('always')
  expect(has(OPENS_HERE)).toBe(true)
  expect(has(OFFER)).toBe(false)
  expect(screen.getByRole('status').textContent).toContain(`8 new places. ${OPENS_HERE}`)
  expect(sets.lastShown()!.around).toBe(true)
  expect(mixed(document.body)).toEqual([])
})

test.each(['ask', 'always'] as const)('who has chosen "%s" keeps it, and hears no such sentence', async (chosen) => {
  settings.set({ location: chosen })
  const browser = locationStandIn('prompt')
  world()
  await openApp('/')

  await click(see())
  await browser.come(HERE.lat, HERE.lon)
  await settle()

  expect(settings.get().location).toBe(chosen)
  expect(has(OPENS_HERE)).toBe(false)
})

test('opensAtTheLocation: one request, and no map before it is known where', async () => {
  settings.set({ location: 'always' })
  const map = mapStandIn()
  const browser = locationStandIn('granted')
  const calls = world()
  await openApp('/')

  expect(calls).toHaveLength(0)
  expect(map.maps).toHaveLength(0)
  await browser.come(HERE.lat, HERE.lon)
  await settle()
  await settle()

  expect(browser.asked).toHaveLength(1)
  expect(calls).toHaveLength(1)
  expect(asked(calls, 0)).toEqual(sidesOf(HERE))
  expect(map.live().options.section).toEqual(around(HERE))
})

test('looking is said after 300 ms', async () => {
  vi.useFakeTimers()
  settings.set({ location: 'always' })
  locationStandIn('granted')
  standIn()
  await openApp('/')
  expect(has('Looking for your location')).toBe(false)

  await act(() => vi.advanceTimersByTimeAsync(300))

  expect(has('Looking for your location')).toBe(true)
})

test('after a click the button is busy while it looks, and says so after 300 ms', async () => {
  locationStandIn('prompt')
  world()
  await openApp('/')
  vi.useFakeTimers({ shouldAdvanceTime: true })

  await click(see())
  expect(see().getAttribute('aria-busy')).toBe('true')
  await act(() => vi.advanceTimersByTimeAsync(300))

  expect(has('Looking for your location')).toBe(true)
})

test('tooLate: after 3 seconds it opens downtown and says why, and a late position changes nothing', async () => {
  vi.useFakeTimers()
  settings.set({ location: 'always' })
  const browser = locationStandIn('granted')
  const calls = world()
  await openApp('/')

  await act(() => vi.advanceTimersByTimeAsync(3_000))
  await settle()

  expect(asked(calls, 0)).toEqual(sidesOf(DOWNTOWN))
  expect(has('Your location could not be found, so this is downtown Seattle')).toBe(true)
  await browser.come(HERE.lat, HERE.lon)
  await settle()
  expect(calls).toHaveLength(1)
  expect(text()).not.toContain('from you')
})

test('denied at opening opens downtown and says why', async () => {
  settings.set({ location: 'always' })
  const browser = locationStandIn('granted')
  const calls = world()
  await openApp('/')

  await browser.refuse(1)
  await settle()

  expect(asked(calls, 0)).toEqual(sidesOf(DOWNTOWN))
  expect(text()).toContain('This app may not use your location, so this is downtown Seattle.')
})

test('nothingAround: downtown with a second request, and why', async () => {
  settings.set({ location: 'always' })
  const browser = locationStandIn('granted')
  const calls = standIn((_, n) => (n === 0 ? answer([], 0, 0) : answer(cards(1, 8))))
  await openApp('/')

  await browser.come(HERE.lat, HERE.lon)
  await settle()
  await settle()

  expect(calls).toHaveLength(2)
  expect(asked(calls, 1)).toEqual(sidesOf(DOWNTOWN))
  expect(has('We have nothing around you yet, so this is downtown Seattle')).toBe(true)
})

test('nothing around after a click: the places stay, and the whole region is offered', async () => {
  const browser = locationStandIn('prompt')
  standIn((_, n) => (n === 1 ? answer([], 0, 0) : answer(cards(n * 8 + 1, 8))))
  await openApp('/')

  await click(see())
  await browser.come(HERE.lat, HERE.lon)
  await settle()

  expect(heading()).toBe('Place 1')
  expect(has('We have nothing around you yet')).toBe(true)
  expect(screen.getByRole('button', { name: 'Show the whole region' })).toBeTruthy()
  // Nothing was promised.
  expect(settings.chose('location')).toBe(false)
})

test.each([
  [1, 'This app may not use your location. You can allow it in your browser’s settings for this site'],
  [2, 'Your location could not be found'],
] as const)('the error %i is said, everything else stays, and it goes with the next request', async (code, sentence) => {
  const browser = locationStandIn('prompt')
  const calls = standIn((_, n) => (n === 0 ? answer(cards(1, 8)) : undefined))
  await openApp('/')

  await click(see())
  await browser.refuse(code)
  await settle()

  expect(has(sentence)).toBe(true)
  expect(heading()).toBe('Place 1')
  expect(calls).toHaveLength(1)
  expect(see().getAttribute('aria-busy')).toBe('false')
  expect(settings.chose('location')).toBe(false)
  expect(screen.getByRole('status').textContent).toContain(sentence)

  await click(search())
  expect(has(sentence)).toBe(false)
})

test('a second click does not ask twice', async () => {
  const browser = locationStandIn('prompt')
  world()
  await openApp('/')

  await click(see())
  await click(see())

  expect(browser.asked).toHaveLength(1)
})

test('"Search this area" while the question is open gives the search up', async () => {
  const browser = locationStandIn('prompt')
  const calls = world()
  await openApp('/')
  await click(see())

  await click(search())
  await browser.change('granted')
  await browser.come(HERE.lat, HERE.lon)
  await settle()

  expect(calls).toHaveLength(2)
  expect(heading()).toBe('Place 9')
  expect(see().getAttribute('aria-busy')).toBe('false')
  expect(settings.chose('location')).toBe(false)
  expect(text()).not.toContain('from you')
})

test('the location asked while an area is being loaded takes its place', async () => {
  const browser = locationStandIn('prompt')
  const calls = standIn((_, n) => (n === 0 ? answer(cards(1, 8)) : undefined))
  await openApp('/')

  await click(search())
  await click(see())

  expect(calls[1]!.signal.aborted).toBe(true)
  expect(browser.asked).toHaveLength(1)
})

test('leaving the screen gives the search up', async () => {
  const browser = locationStandIn('prompt')
  const calls = world()
  const router = await openApp('/')
  await click(see())

  await go(router, '/settings')
  await browser.come(HERE.lat, HERE.lon)
  await settle()

  expect(calls).toHaveLength(1)
  expect(settings.chose('location')).toBe(false)
})

test('a request around the reader that fails can be tried again, and then counts as a yes', async () => {
  const browser = locationStandIn('prompt')
  const calls = standIn((_, n) => (n === 1 ? 503 : answer(cards(n * 8 + 1, 8))))
  await openApp('/')
  await click(see())
  await browser.come(HERE.lat, HERE.lon)
  await settle()
  expect(settings.chose('location')).toBe(false)

  await click(screen.getByRole('button', { name: 'Try again' }))

  expect(asked(calls, 2)).toEqual(sidesOf(HERE))
  expect(sets.lastShown()!.around).toBe(true)
  expect(settings.get().location).toBe('always')
})

test('withNeverThereIsNoButton and no offer', async () => {
  settings.set({ location: 'never' })
  locationStandIn('granted')
  world()

  await openApp('/')

  expect(noSee()).toBe(null)
  expect(has(OFFER)).toBe(false)
})

test('the panel says how far the chosen place is once the position is known, in the chosen unit', async () => {
  const browser = locationStandIn('prompt')
  world()
  await openApp('/')
  const chosen = () => within(screen.getByRole('region', { name: 'The chosen place' }))
  expect(chosen().queryByText(/from you/)).toBe(null)
  expect(chosen().queryByText('Distances are straight lines')).toBe(null)

  await click(see())
  await browser.come(HERE.lat, HERE.lon)
  await settle()

  // Place 9 lies at 47.6, -122.33.
  expect(chosen().getByText('3.7 mi from you')).toBeTruthy()
  expect(chosen().getByText('Distances are straight lines')).toBeTruthy()
  act(() => settings.set({ distances: 'km' }))
  expect(chosen().getByText('6.0 km from you')).toBeTruthy()
  act(() => settings.set({ location: 'never' }))
  expect(chosen().queryByText(/from you/)).toBe(null)
})

test('on a phone the sentences stand below the map, not on it', async () => {
  vi.stubGlobal('matchMedia', (query: string) => ({
    matches: query === '(max-width: 47.4375em)',
    addEventListener: () => undefined,
    removeEventListener: () => undefined,
  }))
  const browser = locationStandIn('prompt')
  world()
  await openApp('/')
  await click(see())
  await browser.refuse(2)
  await settle()

  const stage = document.querySelector('.stage')!
  for (const words of [OFFER, 'Your location could not be found']) {
    expect(stage.contains(sentence(words))).toBe(false)
    expect(stage.nextElementSibling!.contains(sentence(words))).toBe(true)
  }
  expect(stage.contains(see())).toBe(true)
})

test('on a wide screen they stay with the buttons on the map', async () => {
  locationStandIn('prompt')
  world()
  await openApp('/')

  expect(document.querySelector('.controls')!.contains(sentence(OFFER))).toBe(true)
})

test('without a map the button for new places keeps its name', async () => {
  vi.mocked(createMap).mockResolvedValue(null)
  locationStandIn('prompt')
  world()

  await openApp('/')

  expect(screen.getByRole('button', { name: 'New places' })).toBeTruthy()
  expect(screen.queryByRole('button', { name: 'Search this area' })).toBe(null)
})

test('"Never", chosen in another tab while looking, ends the search without a trace', async () => {
  const browser = locationStandIn('prompt')
  const calls = world()
  await openApp('/')
  vi.useFakeTimers({ shouldAdvanceTime: true })
  await click(see())

  act(() => settings.set({ location: 'never' }))
  await browser.come(HERE.lat, HERE.lon)
  await act(() => vi.advanceTimersByTimeAsync(300))

  expect(calls).toHaveLength(1)
  expect(has('Looking for your location')).toBe(false)
  expect(has('Loading places')).toBe(false)
})

test('"Never", chosen in another tab while the app opens, opens downtown', async () => {
  settings.set({ location: 'always' })
  const browser = locationStandIn('granted')
  const calls = world()
  await openApp('/')

  act(() => settings.set({ location: 'never' }))
  await browser.come(HERE.lat, HERE.lon)
  await settle()

  expect(asked(calls, 0)).toEqual(sidesOf(DOWNTOWN))
})
