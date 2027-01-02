import { act, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeAll, beforeEach, expect, test, vi } from 'vitest'
import { around, DOWNTOWN } from '../geo.ts'
import { createMap } from '../map/create.ts'
import { pages } from '../item/pages.ts'
import { settings } from '../settings/settings.ts'
import { locationStandIn } from '../test-standin-location.ts'
import { mapStandIn } from '../test-standin-map.ts'
import { answer, card, cards, go, lastSaid, mixed, openApp, settle, slowAfter, standIn } from '../test-standin.ts'
import { forgetPosition } from './locate.ts'
import { sets } from './sets.ts'
import { showState } from './show.ts'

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
const NOWHERE = { lat: 46.123456, lon: -121.234567 }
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
const DENIED = 'This app may not use your location. You can allow it in your browser\u2019s settings for this site'
const OPENS_HERE = 'From now on the app opens at your location, if your browser allows it. You can change this in Settings'
const ASKS_AGAIN = 'Your browser wants to ask again before it shares your location, so this is downtown Seattle'
const NOT_ALLOWED =
  'This app may not use your location, so this is downtown Seattle. You can allow it in your browser\u2019s settings for this site'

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
  expect(has(ASKS_AGAIN)).toBe(true)
  expect(screen.getByRole('status').textContent).toContain(`8 new places. ${ASKS_AGAIN}`)
  expect(sets.lastShown()!.notice).toBe('askAgain')
})

test.each([
  ['denied', NOT_ALLOWED],
  ['unknown', ASKS_AGAIN],
] as const)('"always" with a permission that is %s opens downtown and says why, and a click asks', async (permission, why) => {
  settings.set({ location: 'always' })
  const browser = locationStandIn(permission)
  const calls = world()

  await openApp('/')

  expect(browser.asked).toHaveLength(0)
  expect(calls).toHaveLength(1)
  expect(asked(calls, 0)).toEqual(sidesOf(DOWNTOWN))
  expect(has(why)).toBe(true)
  expect(screen.getByRole('status').textContent).toContain(why)
  await click(see())
  expect(browser.asked).toHaveLength(1)
})

test.each([
  [undefined, 'prompt'],
  ['ask', 'denied'],
  ['ask', 'unknown'],
  ['never', 'prompt'],
] as const)('without "always" (%s, permission %s) nothing is said about it', async (chosen, permission) => {
  if (chosen) settings.set({ location: chosen })
  locationStandIn(permission)
  world()

  await openApp('/')

  expect(text()).not.toContain('downtown Seattle')
  expect(sets.lastShown()!.notice).toBe(null)
})

test.each(['ask', 'never'] as const)('that the browser wants to ask again goes with "%s", and stays gone after a reset', async (chosen) => {
  settings.set({ location: 'always' })
  locationStandIn('prompt')
  world()
  await openApp('/')
  expect(has(ASKS_AGAIN)).toBe(true)

  otherTab(chosen)
  expect(has(ASKS_AGAIN)).toBe(false)
  resetElsewhere()
  expect(has(ASKS_AGAIN)).toBe(false)
})

/** Opened with "always" where the browser wants to ask again, and "See what's around you" clicked. */
async function askedAgain(permission: 'prompt' | 'unknown' = 'prompt') {
  settings.set({ location: 'always' })
  const browser = locationStandIn(permission)
  world()
  const router = await openApp('/')
  expect(has(ASKS_AGAIN)).toBe(true)
  await click(see())
  return { browser, router }
}

test('that the browser wants to ask again goes once the reader has answered with Block', async () => {
  const { browser } = await askedAgain()

  await browser.refuse(1)
  await settle()

  expect(has(DENIED)).toBe(true)
  expect(has(ASKS_AGAIN)).toBe(false)
})

test('the same with Allow, before the places come and after going back', async () => {
  const { browser, router } = await askedAgain()

  await browser.change('granted')
  expect(has(ASKS_AGAIN)).toBe(false)

  await browser.come(HERE.lat, HERE.lon)
  await settle()
  expect(heading()).not.toBe('Place 1')
  await go(router, -1)
  expect(heading()).toBe('Place 1')
  expect(has(ASKS_AGAIN)).toBe(false)
})

test.each(['prompt', 'unknown'] as const)('the same where the permission stays "%s" after a yes, as one for a single visit can', async (permission) => {
  const { browser, router } = await askedAgain(permission)

  await browser.come(HERE.lat, HERE.lon)
  await settle()
  await go(router, -1)

  expect(heading()).toBe('Place 1')
  expect(has(ASKS_AGAIN)).toBe(false)
})

test('a question that is closed without an answer leaves it: the browser will ask again', async () => {
  const { browser } = await askedAgain()

  await browser.dismiss()
  await settle()

  expect(has(ASKS_AGAIN)).toBe(true)
})

test('"Never", chosen while the browser is asked about the permission: nothing is said', async () => {
  settings.set({ location: 'always' })
  const answers: (() => void)[] = []
  locationStandIn('prompt')
  const status = Object.assign(new EventTarget(), { state: 'prompt' })
  Object.assign(navigator, { permissions: { query: () => new Promise((resolve) => answers.push(() => resolve(status))) } })
  world()
  await openApp('/')

  otherTab('never')
  await act(async () => answers.forEach((answer) => answer()))
  await settle()

  expect(sets.lastShown()!.notice).toBe(null)
  expect(text()).not.toContain('downtown Seattle')
})

test.each([
  ['there is no map', 'New places'],
  ['the map loads', 'Search this area'],
])('"Never" while %s: "%s" asks for downtown, not for the area around the reader again', async (when, name) => {
  if (when === 'there is no map') vi.mocked(createMap).mockResolvedValue(null)
  const browser = locationStandIn('prompt')
  const calls = world()
  await openApp('/')
  await click(see())
  await browser.come(HERE.lat, HERE.lon)
  await settle()
  // Still around the reader after one more request for the same part.
  await click(screen.getByRole('button', { name }))
  expect(asked(calls, 2)).toEqual(sidesOf(HERE))

  otherTab('never')
  await click(screen.getByRole('button', { name }))

  expect(asked(calls, 3)).toEqual(sidesOf(DOWNTOWN))
  expect(sets.lastShown()!.around).toBeUndefined()
})

test('asking again for the part around the reader is no yes to the location', async () => {
  vi.mocked(createMap).mockResolvedValue(null)
  const browser = locationStandIn('prompt')
  world()
  await openApp('/')
  await click(see())
  await browser.come(HERE.lat, HERE.lon)
  await settle()

  resetElsewhere()
  await click(screen.getByRole('button', { name: 'New places' }))

  expect(settings.chose('location')).toBe(false)
  expect(sets.lastShown()!.notice).toBe(null)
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

/** As another tab of this browser does: the storage changes, and this one is told. */
const otherTab = (location: 'always' | 'ask' | 'never') =>
  act(() => {
    localStorage.setItem('curiosity.settings.1', JSON.stringify({ location }))
    window.dispatchEvent(new StorageEvent('storage', { key: 'curiosity.settings.1' }))
  })

/** Answers only the requests named, so that the test can hold the others back. */
const holding = (...held: number[]) => standIn((_, n) => (held.includes(n) ? undefined : answer(cards(n * 8 + 1, 8))))

const reply = async (calls: ReturnType<typeof standIn>, number: number, with_: Parameters<ReturnType<typeof standIn>[number]['answer']>[0]) => {
  await act(async () => calls[number]!.answer(with_))
  await settle()
}

const loading = () => has('Looking for your location') || has('Loading places')
const failed = () => has('This could not be loaded')
const retry = () => screen.queryByRole('button', { name: 'Try again' })

/** A click on "See what's around you" and a position: the request around the reader is on its way. */
async function searching(calls: ReturnType<typeof standIn>) {
  const browser = locationStandIn('prompt')
  await openApp('/')
  await click(see())
  await browser.come(HERE.lat, HERE.lon)
  await settle()
  expect(asked(calls, 1)).toEqual(sidesOf(HERE))
}

/** A tab that opens at the reader's location, up to the request around them. */
async function openingThere() {
  settings.set({ location: 'always' })
  const browser = locationStandIn('granted')
  await openApp('/')
  await browser.come(HERE.lat, HERE.lon)
  await settle()
}

test.each([
  ['with places', answer(cards(9, 8))],
  ['with none', answer([], 0, 0)],
  ['with a failure', 503],
])('"Never" while the request after a click is on its way, answered %s: the answer is dropped', async (_, late) => {
  vi.useFakeTimers({ shouldAdvanceTime: true })
  const calls = holding(1)
  await searching(calls)
  await act(() => vi.advanceTimersByTimeAsync(300))
  expect(loading()).toBe(true)

  otherTab('never')
  await reply(calls, 1, late)

  expect(settings.get().location).toBe('never')
  expect(heading()).toBe('Place 1')
  expect(sets.lastShown()!.places[0]!.label).toBe('Place 1')
  expect(sets.shown()).toHaveLength(8)
  expect(loading()).toBe(false)
  expect(failed()).toBe(false)
  expect(has('We have nothing around you yet')).toBe(false)
  expect(has(OPENS_HERE)).toBe(false)
  expect(calls).toHaveLength(2)
})

test('"When I ask" while the request after a click is on its way: the places come, without the sentence', async () => {
  const calls = holding(1)
  await searching(calls)

  otherTab('ask')
  await reply(calls, 1, answer(cards(9, 8)))

  expect(heading()).toBe('Place 9')
  expect(settings.get().location).toBe('ask')
  expect(sets.lastShown()!.notice).toBe(null)
  expect(screen.getByRole('status').textContent).not.toContain('From now on')
})

test.each([
  ['with places', answer(cards(1, 8))],
  ['with a failure', 503],
])('"Never" while the app opens around the reader, answered %s: downtown, without a sentence', async (_, late) => {
  const calls = standIn()
  await openingThere()

  otherTab('never')
  await reply(calls, 0, late)

  expect(calls).toHaveLength(2)
  expect(asked(calls, 1)).toEqual(sidesOf(DOWNTOWN))
  await reply(calls, 1, answer(cards(9, 8)))
  expect(heading()).toBe('Place 9')
  expect(sets.lastShown()!.notice).toBe(null)
  expect(sets.lastShown()!.around).toBeUndefined()
  expect(sets.shown()).toHaveLength(8)
  expect(settings.get().location).toBe('never')
  expect(failed()).toBe(false)
})

test('"When I ask" while the app opens around the reader: the places come, and the choice stays', async () => {
  const calls = standIn()
  await openingThere()

  otherTab('ask')
  await reply(calls, 0, answer(cards(9, 8)))

  expect(calls).toHaveLength(1)
  expect(heading()).toBe('Place 9')
  expect(sets.lastShown()!.around).toBe(true)
  expect(sets.lastShown()!.notice).toBe(null)
  expect(settings.get().location).toBe('ask')
})

test('"Never" after a failed request around the reader: "Try again" asks for downtown', async () => {
  const calls = standIn()
  await openingThere()
  await reply(calls, 0, 503)

  otherTab('never')
  await click(retry()!)

  expect(calls).toHaveLength(2)
  expect(asked(calls, 1)).toEqual(sidesOf(DOWNTOWN))
  await reply(calls, 1, answer(cards(9, 8)))
  expect(heading()).toBe('Place 9')
  expect(sets.lastShown()!.notice).toBe(null)
  expect(retry()).toBe(null)
})

test('"Never" after a failed request around the reader, with places: the failure and its button go', async () => {
  const calls = holding(1)
  await searching(calls)
  await reply(calls, 1, 503)
  expect(retry()).not.toBe(null)

  otherTab('never')

  expect(failed()).toBe(false)
  expect(retry()).toBe(null)
  // Not back with another choice either.
  otherTab('ask')
  expect(retry()).toBe(null)
  expect(calls).toHaveLength(2)
})

test.each([
  ['ask', false],
  ['never', false],
  ['always', true],
] as const)('the sentence about opening here, after "%s" was chosen: shown %s', async (chosen, shown) => {
  const browser = locationStandIn('prompt')
  world()
  const router = await openApp('/')
  await click(see())
  await browser.come(HERE.lat, HERE.lon)
  await settle()
  expect(has(OPENS_HERE)).toBe(true)

  await go(router, '/settings')
  act(() => settings.set({ location: chosen }))
  await go(router, '/')

  expect(heading()).toBe('Place 9')
  expect(has(OPENS_HERE)).toBe(shown)
})

test('the other sentences of a set stay, whatever is chosen', async () => {
  locationStandIn('prompt')
  standIn(() => answer(cards(1, 8), 0))
  await openApp('/')

  otherTab('never')

  expect(has('These are the last new ones here')).toBe(true)
})

test.each([
  ['prompt', true],
  ['unknown', true],
  ['granted', false],
  ['denied', false],
] as const)('with a permission that is %s the offer says "Your browser asks first": %s', async (permission, offered) => {
  locationStandIn(permission)
  world()

  await openApp('/')

  expect(has(OFFER)).toBe(offered)
  expect(see()).toBeTruthy()
})

test('the offer follows the permission', async () => {
  const browser = locationStandIn('prompt')
  world()
  await openApp('/')

  await browser.change('denied')
  expect(has(OFFER)).toBe(false)
  await browser.change('prompt')
  expect(has(OFFER)).toBe(true)
})

test('after a refusal is said, the sign that the reader is looked for does not speak any more', async () => {
  const browser = locationStandIn('prompt')
  standIn(() => answer(cards(1, 8)))
  await openApp('/')
  vi.useFakeTimers()
  await act(async () => see().click())
  slowAfter(DENIED)

  await browser.refuse(1)
  await settle()

  expect(lastSaid()!.textContent).toBe(DENIED)
})


/** As "Reset all settings" in another tab does: nothing chosen is stored any more. */
const resetElsewhere = () =>
  act(() => {
    localStorage.setItem('curiosity.settings.1', '{}')
    window.dispatchEvent(new StorageEvent('storage', { key: 'curiosity.settings.1' }))
  })

test('"Reset all settings" in another tab forgets the position in this one', async () => {
  const browser = locationStandIn('prompt')
  world()
  await openApp('/')
  await click(see())
  await browser.come(HERE.lat, HERE.lon)
  await settle()
  expect(text()).toContain('from you')

  resetElsewhere()

  expect(text()).not.toContain('from you')
})

test('a position that is on its way when the settings are reset elsewhere is not kept for distances', async () => {
  const browser = locationStandIn('prompt')
  world()
  await openApp('/')
  await click(see())
  await settle()

  resetElsewhere()
  await browser.come(HERE.lat, HERE.lon)
  await settle()

  expect(heading()).toBe('Place 9')
  expect(text()).not.toContain('from you')
})

test('nothing around at opening: no map is made around the reader, and one sign says that it waits', async () => {
  settings.set({ location: 'always' })
  const map = mapStandIn()
  const browser = locationStandIn('granted')
  const calls = standIn()
  vi.useFakeTimers()
  await openApp('/')
  await browser.come(HERE.lat, HERE.lon)
  await act(() => vi.advanceTimersByTimeAsync(300))
  await settle()

  expect(map.maps).toHaveLength(0)
  expect(has('Loading places')).toBe(true)
  await reply(calls, 0, answer([], 0, 0))
  await reply(calls, 1, answer(cards(1, 8)))

  expect(map.live().options.section).toEqual(around(DOWNTOWN))
  // Also none that was made and given up: strict mode makes one more than it keeps.
  expect(map.maps.map((one) => one.options.section)).toEqual(map.maps.map(() => around(DOWNTOWN)))
})

test.each([
  ['found, and the answer dropped', (browser: ReturnType<typeof locationStandIn>) => browser.come(HERE.lat, HERE.lon)],
  ['not found', (browser: ReturnType<typeof locationStandIn>) => browser.refuse(2)],
  ['refused', (browser: ReturnType<typeof locationStandIn>) => browser.refuse(1)],
])('"Never" while the app opens, the location %s: downtown, without a word about the location', async (_, ends) => {
  settings.set({ location: 'always' })
  const map = mapStandIn()
  const browser = locationStandIn('granted')
  const calls = standIn((url, n) => (n === 0 && url.searchParams.get('south') === String(around(HERE).south) ? undefined : answer(cards(9, 8))))
  await openApp('/')

  otherTab('never')
  await ends(browser)
  await settle()
  await settle()

  expect(sets.lastShown()!.notice).toBe(null)
  expect(text()).not.toContain('downtown Seattle')
  expect(map.live().options.section).toEqual(around(DOWNTOWN))
  expect(calls).toHaveLength(1)
})

test('"Never" while downtown is asked for, after the location was not found: no word about it', async () => {
  settings.set({ location: 'always' })
  const browser = locationStandIn('granted')
  const calls = standIn()
  await openApp('/')
  await browser.refuse(2)
  await settle()

  otherTab('never')
  await reply(calls, 0, answer(cards(9, 8)))

  expect(sets.lastShown()!.notice).toBe(null)
  expect(text()).not.toContain('downtown Seattle')
})

test('"Never" elsewhere takes "Try again" away while it has the focus: the heading gets it', async () => {
  const calls = holding(1)
  await searching(calls)
  await reply(calls, 1, 503)
  act(() => retry()!.focus())

  otherTab('never')

  expect(retry()).toBe(null)
  expect(document.activeElement).toBe(screen.getByRole('heading', { level: 1 }))
})

const LAST = 'These are the last new ones here'

test('a first yes with the last new places says both: that the app opens here, and that these are the last', async () => {
  const browser = locationStandIn('prompt')
  standIn((_, n) => answer(cards(n * 8 + 1, 8), n === 0 ? 100 : 0))
  const router = await openApp('/')

  await click(see())
  await browser.come(HERE.lat, HERE.lon)
  await settle()

  expect(has(OPENS_HERE)).toBe(true)
  expect(has(LAST)).toBe(true)
  expect(screen.getByRole('status').textContent).toContain(`8 new places. ${OPENS_HERE}. ${LAST}`)

  // The promise goes with the setting, what is said about the places stays.
  await go(router, '/settings')
  act(() => settings.set({ location: 'ask' }))
  await go(router, '/')
  expect(has(OPENS_HERE)).toBe(false)
  expect(has(LAST)).toBe(true)
})

test('a search that has waited longer than 10 seconds begins anew with another click', async () => {
  const browser = locationStandIn('prompt')
  const calls = world()
  await openApp('/')
  vi.useFakeTimers({ shouldAdvanceTime: true })
  await click(see())

  vi.advanceTimersByTime(9_000)
  await click(see())
  expect(browser.asked).toHaveLength(1)

  vi.advanceTimersByTime(1_001)
  await click(see())
  expect(browser.asked).toHaveLength(2)
  expect(see().getAttribute('aria-busy')).toBe('true')

  // Only the new search counts.
  await browser.come(NOWHERE.lat, NOWHERE.lon, 0)
  await settle()
  expect(calls).toHaveLength(1)
  await browser.come(HERE.lat, HERE.lon, 1)
  await settle()
  expect(calls).toHaveLength(2)
  expect(asked(calls, 1)).toEqual(sidesOf(HERE))
  expect(heading()).toBe('Place 9')
})

test('once the location is there, a click does not look again while the places are on their way', async () => {
  const calls = holding(1)
  const browser = locationStandIn('prompt')
  await openApp('/')
  vi.useFakeTimers({ shouldAdvanceTime: true })
  await click(see())
  // Late, so that 11 seconds have passed while the request is still young enough to be waited for.
  vi.advanceTimersByTime(9_000)
  await browser.come(HERE.lat, HERE.lon)
  await settle()

  vi.advanceTimersByTime(2_000)
  await click(see())

  expect(browser.asked).toHaveLength(1)
  expect(calls).toHaveLength(2)
})

const NOT_SHARED = 'Your browser did not share your location'

test.each(['prompt', 'unknown'] as const)('a question that is closed without an answer, permission "%s": the browser did not share', async (permission) => {
  const browser = locationStandIn(permission)
  world()
  await openApp('/')
  await click(see())

  await browser.dismiss()
  await settle()

  expect(has(NOT_SHARED)).toBe(true)
  expect(has(DENIED)).toBe(false)
  expect(screen.getByRole('status').textContent).toContain(NOT_SHARED)
  expect(settings.chose('location')).toBe(false)
  await click(search())
  expect(has(NOT_SHARED)).toBe(false)
})

test('the same where the app opens at the location: downtown, and that the browser did not share', async () => {
  settings.set({ location: 'always' })
  const browser = locationStandIn('granted')
  const calls = world()
  await openApp('/')

  await browser.dismiss()
  await settle()

  expect(asked(calls, 0)).toEqual(sidesOf(DOWNTOWN))
  expect(has(`${NOT_SHARED}, so this is downtown Seattle`)).toBe(true)
  expect(text()).not.toContain('may not use your location')
})

test('an opening that "Explore" replaced does not say where the map opens', async () => {
  settings.set({ location: 'always' })
  const map = mapStandIn()
  const browser = locationStandIn('granted')
  const calls = holding(0, 1)
  await openApp('/')
  await browser.come(HERE.lat, HERE.lon)
  await settle()

  await click(screen.getByRole('link', { name: 'Explore' }))

  expect(map.maps).toHaveLength(0)
  await browser.come(NOWHERE.lat, NOWHERE.lon)
  await settle()
  await reply(calls, 1, answer([], 0, 0))
  expect(map.maps.map((one) => one.options.section)).toEqual(map.maps.map(() => around(DOWNTOWN)))
  expect(map.maps.length).toBeGreaterThan(0)
})

test.each(['the reader is looked for', 'the places are on their way'])('"Show on the map" takes over an opening while %s: the map still comes', async (when) => {
  settings.set({ location: 'always' })
  const map = mapStandIn()
  const browser = locationStandIn('granted')
  const calls = holding(0, 1)
  const router = await openApp('/')
  if (when === 'the places are on their way') {
    await browser.come(HERE.lat, HERE.lon)
    await settle()
  }

  await go(router, { pathname: '/', state: showState('Q500', HERE) })
  await reply(calls, calls.length - 1, answer([card(500), ...cards(1, 7)]))

  expect(map.maps.length).toBeGreaterThan(0)
})
