import { StrictMode } from 'react'
import { act, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { createMemoryRouter } from 'react-router'
import { RouterProvider } from 'react-router/dom'
import { afterEach, beforeAll, beforeEach, expect, test, vi } from 'vitest'
import { routes } from '../routes.tsx'
import { answer, card, cards, lastSaid, page as itemPage, slowAfter, standIn } from '../test-standin.ts'
import { pages } from '../item/pages.ts'
import { around } from '../geo.ts'
import { sets } from './sets.ts'

// Loaded before, so that it does not arrive in the middle of a test.
beforeAll(() => import('../map/MapView.tsx'))
beforeEach(() => {
  sets.clear()
  pages.clear()
})
afterEach(() => {
  vi.useRealTimers()
  vi.restoreAllMocks()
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
  return { router, unmount: view.unmount }
}

async function click(name: string | RegExp) {
  await userEvent.click(screen.getByRole('button', { name }))
  await settle()
}

const heading = () => screen.getByRole('heading', { level: 1 }).textContent
const listed = () => within(screen.getByRole('list')).getAllByRole('button')
const chosen = () => listed().find((button) => button.getAttribute('aria-pressed') === 'true')!
const page = () => document.querySelector('main')!.textContent
// The photo is a link for the mouse only and hidden from screen readers, so the search has to look there.
const photo = () => screen.queryByRole('img', { hidden: true })
const links = (name: string) => screen.queryAllByRole('link', { name }).map((link) => link.getAttribute('href'))

test('opensOnDowntownWithOneRequest', async () => {
  const calls = standIn(() => answer(cards(1, 8)))

  await open()

  expect(calls).toHaveLength(1)
  expect(calls[0]!.signal.aborted).toBe(false)
  const sides = ['west', 'south', 'east', 'north'].map((side) => Number(calls[0]!.url.searchParams.get(side)))
  expect(sides[0]).toBeCloseTo(-122.47, 2)
  expect(sides[1]).toBeCloseTo(47.518, 2)
  expect(sides[2]).toBeCloseTo(-122.2, 2)
  expect(sides[3]).toBeCloseTo(47.698, 2)
  expect(heading()).toBe('Place 1')
  expect(listed()).toHaveLength(8)
  expect(said()).toBe('8 new places')
  expect(document.title).toBe('Curiosity Engine')
})

test('aSetIsAStepInTheHistory', async () => {
  const calls = standIn((_, n) => answer(cards(n * 8 + 1, 8)))
  const { router } = await open()
  await click(/Place 3$/)

  await click('Search this area')
  expect(heading()).toBe('Place 9')
  expect(calls[1]!.url.searchParams.get('west')).toBe(calls[0]!.url.searchParams.get('west'))

  await act(() => router.navigate(-1))
  expect(heading()).toBe('Place 3')
  expect(chosen().textContent).toContain('Place 3')

  await act(() => router.navigate(1))
  expect(heading()).toBe('Place 9')
  expect(calls).toHaveLength(2)
})

test('the screen opened again shows the newest set without a request', async () => {
  const calls = standIn(() => answer(cards(1, 8)))
  const first = await open()
  first.unmount()

  await open()

  expect(heading()).toBe('Place 1')
  expect(calls).toHaveLength(1)
})

test('an entry whose set is forgotten counts as one without', async () => {
  standIn(() => answer(cards(1, 8)))
  const { router } = await open()

  await act(() => router.navigate('/', { state: { set: 'gone' } }))

  expect(heading()).toBe('Place 1')
  expect(router.state.location.state).toEqual({ set: sets.lastShown()!.id })
})

test('selectingIsNoStep', async () => {
  standIn(() => answer(cards(1, 8)))
  const { router } = await open()
  const entry = router.state.location.key

  await click(/Place 2$/)

  expect(router.state.location.key).toBe(entry)
  expect(heading()).toBe('Place 2')
  expect(page()).toContain('Reason 2.')
  expect(photo()!.getAttribute('src')).toBe('https://upload.wikimedia.org/2-small.jpg')
  expect(photo()!.getAttribute('alt')).toBe('Photo of Place 2')
  expect(page()).toContain('Painter 2')
  expect(chosen().textContent).toContain('Place 2')
  expect(sets.lastShown()!.selected).toBe('Q2')
})

test('twoFastClicksGiveOneSet', async () => {
  const calls = standIn((_, n) => (n === 0 ? answer(cards(1, 8)) : undefined))
  await open()
  const button = screen.getByRole('button', { name: 'Search this area' })

  await userEvent.click(button)
  expect(button.getAttribute('aria-busy')).toBe('true')
  await userEvent.click(button)
  expect(calls).toHaveLength(2)

  calls[1]!.answer(answer(cards(9, 1), 0))
  await settle()

  expect(heading()).toBe('Place 9')
  expect(button.getAttribute('aria-busy')).toBe('false')
  // A new set is no change of screen.
  expect(document.activeElement).toBe(button)
  expect(said()).toBe('1 new place. These are the last new ones here')
  expect(page()).toContain('These are the last new ones here')
})

test('a late answer of a canceled request changes nothing', async () => {
  const calls = standIn((_, n) => (n < 2 ? answer(cards(n * 8 + 1, 8)) : undefined))
  const { router } = await open()
  await click('Search this area')

  await click('Search this area')
  await act(() => router.navigate(-1))
  expect(calls[2]!.signal.aborted).toBe(true)
  calls[2]!.answer(answer(cards(17, 8)))
  await settle()

  expect(heading()).toBe('Place 1')
  expect(sets.shown()).not.toContain('Q17')
  expect(screen.getByRole('button', { name: 'Search this area' }).getAttribute('aria-busy')).toBe('false')

  // The way forward again, to the entry the canceled request was made from.
  await act(() => router.navigate(1))
  expect(screen.getByRole('button', { name: 'Search this area' }).getAttribute('aria-busy')).toBe('false')
  vi.useFakeTimers()
  act(() => vi.advanceTimersByTime(300))
  expect(page()).not.toContain('Loading places')
})

test('a request canceled on the way back leaves no status', async () => {
  vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] })
  standIn((_, n) => (n < 2 ? answer(cards(n * 8 + 1, 8)) : undefined))
  const router = createMemoryRouter(routes, { initialEntries: ['/'] })
  render(<RouterProvider router={router} />)
  await settle()
  await act(async () => screen.getByRole('button', { name: 'Search this area' }).click())
  await settle()
  await act(async () => screen.getByRole('button', { name: 'Search this area' }).click())

  await act(() => router.navigate(-1))
  await act(() => router.navigate(1))
  act(() => vi.advanceTimersByTime(300))

  expect(screen.getByRole('button', { name: 'Search this area' }).getAttribute('aria-busy')).toBe('false')
  expect(page()).not.toContain('Loading places')
})

test('leaving the screen cancels the request', async () => {
  const calls = standIn()
  const { router } = await open()
  expect(calls[0]!.signal.aborted).toBe(false)

  await act(() => router.navigate('/elsewhere'))
  await settle()

  expect(calls[0]!.signal.aborted).toBe(true)
  expect(sets.lastShown()).toBe(null)
})

test('says that they start over', async () => {
  standIn((_, n) => [answer(cards(1, 8), 0, 8), answer([], 0, 8), answer(cards(1, 8), 0, 8)][n])
  await open()

  await click('Search this area')

  expect(page()).toContain('You have seen them all here, so they start over')
  expect(page()).not.toContain('These are the last new ones here')
})

test('withoutHook', async () => {
  standIn(() => answer([card(1, { hook: null })]))

  await open()

  expect(page()).toContain('Thing number 1')
  expect(page()).toContain('Lesser known: we have no story for this one yet')
  expect(listed()[0]!.textContent).toContain('lesser known')
  expect(listed()[0]!.querySelector('.plate')!.classList.contains('lesser')).toBe(true)
  expect(links('Wikipedia')).toEqual([])
})

test('withoutHook and without description', async () => {
  standIn(() => answer([card(1, { hook: null, description: null })]))

  await open()

  expect(heading()).toBe('Place 1')
  expect(page()).toContain('Lesser known: we have no story for this one yet')
})

test('withoutPicture', async () => {
  standIn(() => answer([card(1, { image: null })]))

  await open()

  expect(photo()).toBe(null)
  expect(page()).not.toContain('Photo')
  expect(links('Wikipedia')).toHaveLength(1)
})

test('pictureThatFails', async () => {
  standIn(() => answer(cards(1, 2)))
  await open()

  act(() => {
    photo()!.dispatchEvent(new Event('error'))
  })

  expect(photo()).toBe(null)
  expect(page()).not.toContain('Painter 1')
  expect(links('Wikimedia Commons')).toEqual([])
  expect(page()).toContain('Written by AI from')

  await click(/Place 2$/)
  expect(photo()!).not.toBe(null)
})

const credit = () => document.querySelector('.credit')!.textContent

test('credits', async () => {
  standIn(() => answer(cards(1, 2)))

  await open()

  expect(credit()).toBe('Written by AI from Wikipedia, CC BY-SA 4.0. Photo: Painter 1, CC BY 4.0, Wikimedia Commons')
  expect(links('Wikipedia')).toEqual(['https://en.wikipedia.org/wiki/1'])
  expect(links('CC BY-SA 4.0')).toEqual(['https://creativecommons.org/licenses/by-sa/4.0/'])
  expect(links('CC BY 4.0')).toEqual(['https://creativecommons.org/licenses/by/4.0/'])
  expect(links('Wikimedia Commons')).toEqual(['https://commons.wikimedia.org/wiki/File:1'])
  // Once for all the places, whichever is chosen.
  expect(page()!.split('Names, descriptions and positions from Wikidata')).toHaveLength(2)
  expect(links('Wikidata')).toEqual(['https://www.wikidata.org/'])
})

test('credits of a music hook and a credit line', async () => {
  const plain = card(1)
  standIn(() =>
    answer([
      card(1, {
        hook: { kind: 'music', text: 'Recorded here.', source: { ...plain.hook!.source, name: 'MusicBrainz', url: 'https://musicbrainz.org/x' } },
        image: { ...plain.image!, artist: null, credit: 'City archive', source: { ...plain.image!.source, license: 'none-named', licenseUrl: null } },
      }),
    ]),
  )

  await open()

  expect(credit()).toBe('From MusicBrainz. Photo: City archive, no license named, Wikimedia Commons')
  expect(links('MusicBrainz')).toEqual(['https://musicbrainz.org/x'])
  expect(links('no license named')).toEqual([])
})

test('a picture whose author is not known', async () => {
  standIn(() => answer([card(1, { hook: null, image: { ...card(1).image!, artist: null } })]))

  await open()

  expect(credit()).toBe('Photo: author not named, CC BY 4.0, Wikimedia Commons')
})

test('a long credit folds', async () => {
  vi.spyOn(HTMLElement.prototype, 'scrollHeight', 'get').mockReturnValue(60)
  vi.spyOn(HTMLElement.prototype, 'clientHeight', 'get').mockReturnValue(40)
  const long = 'Somebody with a very long name, '.repeat(6)
  standIn(() => answer([card(1, { image: { ...card(1).image!, artist: long } }), card(2)]))

  await open()
  expect(screen.getByRole('button', { name: 'Read more' })).not.toBe(null)

  await click(/Place 2$/)
  expect(screen.queryByRole('button', { name: 'Read more' })).toBe(null)
})

test('an address that is not of the web is no link and no picture', async () => {
  const plain = card(1)
  const bad = { ...plain.hook!.source, url: 'javascript:alert(1)', licenseUrl: 'javascript:alert(2)' }
  standIn(() =>
    answer([
      card(1, {
        hook: { ...plain.hook!, source: bad },
        image: { ...plain.image!, thumbUrl: 'javascript:alert(3)' },
      }),
    ]),
  )

  await open()

  expect(document.querySelectorAll('[href^="javascript:"], [src^="javascript:"]')).toHaveLength(0)
  expect(credit()).toBe('Written by AI from Wikipedia, CC BY-SA 4.0')
  expect(photo()).toBe(null)
})

test('text from the data is never read as HTML', async () => {
  standIn(() => answer([card(1, { label: '<b>bold</b>' })]))

  await open()

  expect(heading()).toBe('<b>bold</b>')
})

test('nothingHere', async () => {
  const calls = standIn((_, n) => (n === 0 ? answer([], 0, 0) : answer(cards(1, 8))))
  await open()
  expect(page()).toContain('We have no places in this part of the map')
  expect(screen.queryByRole('button', { name: 'Search this area' })).toBe(null)

  await click('Show the whole region')

  expect(calls[1]!.url.searchParams.has('west')).toBe(false)
  expect(heading()).toBe('Place 1')
  expect(page()).not.toContain('We have no places')
})

test.each([503, 500])('apiAway at the start: %i', async (status) => {
  const calls = standIn((_, n) => (n === 0 ? status : answer(cards(1, 8))))
  await open()
  expect(page()).toContain('This could not be loaded')
  expect(heading()).toBe('Explore')

  await click('Try again')

  expect(calls).toHaveLength(2)
  expect(calls[1]!.url.search).toBe(calls[0]!.url.search)
  expect(heading()).toBe('Place 1')
  expect(page()).not.toContain('This could not be loaded')
})

test('apiAway keeps the places that are there', async () => {
  const calls = standIn((_, n) => (n === 1 ? 503 : answer(cards(n * 8 + 1, 8))))
  const { router } = await open()

  await click('Search this area')
  expect(heading()).toBe('Place 1')
  expect(page()).toContain('This could not be loaded')

  await click('Try again')
  expect(calls).toHaveLength(3)
  expect(heading()).toBe('Place 17')
  await act(() => router.navigate(-1))
  expect(heading()).toBe('Place 1')
})

test('loading shows after 300 ms', async () => {
  vi.useFakeTimers()
  standIn()
  await open()

  act(() => vi.advanceTimersByTime(299))
  expect(page()).not.toContain('Loading places')
  act(() => vi.advanceTimersByTime(1))
  expect(page()).toContain('Loading places')
})

const said = () => lastSaid()?.textContent ?? ''
const title = () => screen.getByRole('heading', { level: 1 })
const named = (name: string) => screen.getByRole('button', { name })

test.each([
  ['success', 0],
  ['a second failure first', 1],
])('try again keeps the button, busy and with the focus, until the answer is in: %s', async (_, again) => {
  const calls = standIn((_url, n) => (n === 0 ? 503 : undefined))
  await open()
  expect(said()).toBe('This could not be loaded')

  for (let n = 1; n <= again + 1; n++) {
    const button = named('Try again')
    await userEvent.click(button)
    expect(button.isConnected).toBe(true)
    expect(button.getAttribute('aria-busy')).toBe('true')
    expect(document.activeElement).toBe(button)
    await userEvent.click(button)
    expect(calls).toHaveLength(n + 1)

    const before = lastSaid()
    calls[n]!.answer(n <= again ? 500 : answer(cards(1, 8)))
    await settle()
    if (n <= again) {
      // Said again, and the button stays where the reader is.
      expect(said()).toBe('This could not be loaded')
      expect(lastSaid()).not.toBe(before)
      expect(document.activeElement).toBe(button)
      expect(button.getAttribute('aria-busy')).toBe('false')
    }
  }

  expect(said()).toBe('8 new places')
  expect(screen.queryByRole('button', { name: 'Try again' })).toBe(null)
  expect(document.activeElement).toBe(title())
})

test('the focus is not moved if it was elsewhere when the answer came', async () => {
  const calls = standIn((_, n) => (n === 0 ? 503 : undefined))
  await open()
  await userEvent.click(named('Try again'))
  const elsewhere = screen.getByRole('link', { name: 'Explore' })
  act(() => elsewhere.focus())

  calls[1]!.answer(answer(cards(1, 8)))
  await settle()

  expect(document.activeElement).toBe(elsewhere)
})

test('show the whole region stays, busy, and hands the focus to the heading', async () => {
  const calls = standIn((_, n) => (n === 0 ? answer([], 0, 0) : undefined))
  await open()
  expect(said()).toBe('We have no places in this part of the map')

  const button = named('Show the whole region')
  await userEvent.click(button)
  expect(button.isConnected).toBe(true)
  expect(button.getAttribute('aria-busy')).toBe('true')
  expect(document.activeElement).toBe(button)
  await userEvent.click(button)
  expect(calls).toHaveLength(2)

  calls[1]!.answer(answer(cards(1, 8)))
  await settle()

  expect(said()).toBe('8 new places')
  expect(document.activeElement).toBe(title())
})

test('loading is said when it shows', async () => {
  vi.useFakeTimers()
  standIn()
  await open()
  act(() => vi.advanceTimersByTime(299))
  expect(said()).not.toBe('Loading places')

  act(() => vi.advanceTimersByTime(1))

  expect(said()).toBe('Loading places')
})

test.each([
  ['places', answer(cards(1, 8)), '8 new places'],
  ['a failure', 503, 'This could not be loaded'],
  ['no places', answer([], 0, 0), 'We have no places in this part of the map'],
])('after %s are said, no sign of loading speaks any more', async (_, reply, result) => {
  vi.useFakeTimers()
  const calls = standIn()
  await open()
  slowAfter(result)

  calls[0]!.answer(reply)
  await settle()

  expect(said()).toBe(result)
})

/** Where the heading lies when a place is chosen in the list. */
function headingAt(top: number) {
  vi.spyOn(HTMLElement.prototype, 'getBoundingClientRect').mockImplementation(() => new DOMRect(0, top, 300, 50))
  return vi.spyOn(Element.prototype, 'scrollIntoView')
}

test.each([
  ['above the screen', -98, 'full', 'smooth'],
  ['below the screen', 900, 'full', 'smooth'],
  ['above, with less motion', -98, 'less', 'auto'],
])('a choice in the list brings the heading into view: %s', async (_, top, motion, behavior) => {
  standIn(() => answer(cards(1, 8)))
  await open()
  document.documentElement.dataset.motion = motion
  const scroll = headingAt(top)

  await click(/Place 2$/)

  expect(scroll.mock.contexts).toEqual([title()])
  expect(scroll).toHaveBeenCalledWith({ block: 'nearest', behavior })
  expect(document.activeElement).toBe(chosen())
  delete document.documentElement.dataset.motion
})

test('a choice in the list scrolls nothing if the heading is visible', async () => {
  standIn(() => answer(cards(1, 8)))
  await open()
  const scroll = headingAt(10)

  await click(/Place 2$/)

  expect(scroll).not.toHaveBeenCalled()
})

test('only the clicked button is busy', async () => {
  standIn((_, n) => (n === 0 ? answer(cards(1, 8)) : n === 1 ? 503 : undefined))
  await open()
  await click('Search this area')

  await click('Try again')

  expect(named('Try again').getAttribute('aria-busy')).toBe('true')
  expect(named('Search this area').getAttribute('aria-busy')).toBe('false')
})

test('show the whole region that fails can be tried again', async () => {
  const calls = standIn((_, n) => (n === 0 ? answer([], 0, 0) : n === 1 ? 503 : answer(cards(1, 8))))
  await open()

  await click('Show the whole region')
  expect(said()).toBe('This could not be loaded')
  expect(document.activeElement).toBe(title())

  await click('Try again')
  expect(calls[2]!.url.searchParams.has('west')).toBe(false)
  expect(heading()).toBe('Place 1')
})

test('a heading under the menu of the phone counts as hidden', async () => {
  standIn(() => answer(cards(1, 8)))
  await open()
  document.documentElement.style.scrollPaddingBottom = '64px'
  const scroll = headingAt(window.innerHeight - 60)

  await click(/Place 2$/)

  expect(scroll).toHaveBeenCalledTimes(1)
  document.documentElement.style.scrollPaddingBottom = ''
})

test('Open leads to the page of the chosen place, and so does the photo for the mouse', async () => {
  standIn(() => answer(cards(1, 8)))
  await open()
  await click(/Place 2$/)

  const open_ = screen.getByRole('link', { name: 'Open' })

  expect(open_.getAttribute('href')).toBe('/items/Q2')
  const around = photo()!.closest('a')!
  expect(around.getAttribute('href')).toBe('/items/Q2')
  expect(around.getAttribute('tabindex')).toBe('-1')
  expect(around.getAttribute('aria-hidden')).toBe('true')
})

test('going back to an earlier set says which place is chosen and keeps the focus on the screen', async () => {
  standIn((_, n) => answer(cards(n * 8 + 1, 8)))
  const { router } = await open()
  await click('Search this area')
  await click(/Place 11$/)
  expect(document.activeElement).toBe(chosen())

  await act(() => router.navigate(-1))

  expect(said()).toBe('Place 1 is chosen')
  expect(document.activeElement).toBe(title())

  await act(() => router.navigate(1))
  expect(said()).toBe('Place 11 is chosen')
})

test('going back leaves a focus that stays where it is', async () => {
  standIn((_, n) => answer(cards(n * 8 + 1, 8)))
  const { router } = await open()
  await click('Search this area')
  const menu = screen.getByRole('link', { name: 'Explore' })
  act(() => menu.focus())

  await act(() => router.navigate(-1))

  expect(said()).toBe('Place 1 is chosen')
  expect(document.activeElement).toBe(menu)
})

test('a new set that came by a click is only said to have come', async () => {
  standIn((_, n) => answer(cards(n * 8 + 1, 8)))
  await open()
  // The element too: the first set was said in the same words.
  const before = lastSaid()
  await click('Search this area')

  expect(lastSaid()).not.toBe(before)
  expect(said()).toBe('8 new places')
})

// "Show on the map" on the page of a place, and the step it leads to.
const AWAY = { lat: 47.7, lon: -122.2 }
const WANTED = card(42, { location: AWAY })
const wantedPage = itemPage(42, { location: AWAY })
const withWanted = () => [WANTED, ...cards(101, 7)]
const step = { show: { qid: 'Q42', at: AWAY } }
const asked = (url: URL) => ({ include: url.searchParams.get('include'), sides: sides(url) })
const sides = (url: URL) => ['west', 'south', 'east', 'north'].map((side) => Number(url.searchParams.get(side)))
const aroundWanted = () => {
  const { west, south, east, north } = around(AWAY)
  return { include: 'Q42', sides: [west, south, east, north] }
}
const places = (calls: ReturnType<typeof standIn>) => calls.filter((call) => call.url.pathname === '/api/v1/suggestions')

/** Explore with a set, then the page of a place, then its "Show on the map". */
async function showOnTheMap(reply: (n: number) => ReturnType<typeof answer> | number | undefined) {
  let n = 0
  const calls = standIn((url) => (url.pathname === '/api/v1/suggestions' ? reply(n++) : wantedPage))
  const { router, unmount } = await open()
  await act(() => router.navigate('/items/Q42'))
  await settle()
  await userEvent.click(screen.getByRole('button', { name: 'Show on the map' }))
  await settle()
  return { calls, router, unmount }
}

test('showOnTheMap: asks for the place and 10 km around it, chooses it and is one step', async () => {
  const { calls, router } = await showOnTheMap((n) => answer(n === 0 ? cards(1, 8) : withWanted()))

  expect(places(calls)).toHaveLength(2)
  expect(asked(places(calls)[1]!.url)).toEqual(aroundWanted())
  expect(places(calls)[1]!.url.searchParams.get('exclude')).toContain('Q1,')
  expect(heading()).toBe('Place 42')
  expect(chosen().textContent).toContain('Place 42')
  expect(listed()).toHaveLength(8)
  expect(router.state.location.state).toEqual({ set: sets.lastShown()!.id })

  await act(() => router.navigate(-1))
  expect(router.state.location.pathname).toBe('/items/Q42')
  expect(heading()).toBe('Place 42')
  await act(() => router.navigate(1))
  expect(router.state.location.pathname).toBe('/')
  expect(chosen().textContent).toContain('Place 42')
  // The set of before lies behind the page.
  await act(() => router.navigate(-2))
  expect(heading()).toBe('Place 1')
  expect(calls).toHaveLength(3)
})

test('showOnTheMap: a place that the answer does not hold leaves the usual one chosen', async () => {
  await showOnTheMap(() => answer(cards(1, 8)))

  expect(heading()).toBe('Place 1')
  expect(chosen().textContent).toContain('Place 1')
})

test('showOnTheMap: while the answer is on its way, the last set is not shown as if it were it', async () => {
  const { calls } = await showOnTheMap((n) => (n === 0 ? answer(cards(1, 8)) : undefined))

  expect(heading()).toBe('Explore')
  expect(screen.queryByRole('list')).toBe(null)
  expect(page()).not.toContain('Reason 1.')
  expect(screen.queryByRole('button', { name: 'Search this area' })).toBe(null)

  places(calls)[1]!.answer(answer(withWanted()))
  await settle()
  expect(heading()).toBe('Place 42')
})

test('showOnTheMap: the focus goes to the heading once it has the name, so the place is heard once', async () => {
  const heard: (string | null)[] = []
  const listen = (event: FocusEvent) => {
    if (event.target instanceof HTMLHeadingElement) heard.push(event.target.textContent)
  }
  const { calls } = await showOnTheMap((n) => (n === 0 ? answer(cards(1, 8)) : undefined))
  document.addEventListener('focusin', listen)
  const before = lastSaid()

  places(calls)[1]!.answer(answer(withWanted()))
  await settle()
  document.removeEventListener('focusin', listen)

  expect(document.activeElement).toBe(title())
  expect(heard).toEqual(['Place 42'])
  // The set of before the page was said in the same words, so a new element.
  expect(lastSaid()).not.toBe(before)
  expect(said()).toBe('8 new places')
})

test('showOnTheMap: the focus stays where the reader put it while the answer was on its way', async () => {
  const { calls } = await showOnTheMap((n) => (n === 0 ? answer(cards(1, 8)) : undefined))
  const menu = screen.getByRole('link', { name: 'Explore' })
  act(() => menu.focus())

  places(calls)[1]!.answer(answer(withWanted()))
  await settle()

  expect(document.activeElement).toBe(menu)
})

test('showOnTheMap: if the API is away, "Try again" asks for the same place again, and back leads to the page', async () => {
  const { calls, router } = await showOnTheMap((n) => [answer(cards(1, 8)), 503, 503, answer(withWanted())][n])

  expect(page()).toContain('This could not be loaded')
  expect(heading()).toBe('Explore')
  expect(document.activeElement).toBe(title())

  await click('Try again')
  await click('Try again')

  expect(places(calls).slice(1).map((call) => asked(call.url))).toEqual([aroundWanted(), aroundWanted(), aroundWanted()])
  expect(heading()).toBe('Place 42')
  await act(() => router.navigate(-1))
  expect(router.state.location.pathname).toBe('/items/Q42')
})

test('showOnTheMap: after a failure, back still leads to the page', async () => {
  const { router } = await showOnTheMap((n) => (n === 0 ? answer(cards(1, 8)) : 503))

  await act(() => router.navigate(-1))

  expect(router.state.location.pathname).toBe('/items/Q42')
  expect(heading()).toBe('Place 42')
})

test('showOnTheMap: leaving while the answer is on its way gives the request up and adds no set', async () => {
  const { calls, router } = await showOnTheMap((n) => (n === 0 ? answer(cards(1, 8)) : undefined))
  const before = sets.lastShown()!.id

  await act(() => router.navigate(-1))
  await settle()

  expect(places(calls)[1]!.signal.aborted).toBe(true)
  expect(sets.lastShown()!.id).toBe(before)
  expect(sets.shown()).not.toContain('Q42')
})

test('showOnTheMap: a reload before the answer asks again, after it shows the set', async () => {
  const calls = standIn((_, n) => (n === 0 ? undefined : answer(withWanted())))
  const at = async () => {
    const router = createMemoryRouter(routes, { initialEntries: [{ pathname: '/', state: step }] })
    const view = render(
      <StrictMode>
        <RouterProvider router={router} />
      </StrictMode>,
    )
    await settle()
    return { router, unmount: view.unmount }
  }
  const first = await at()
  // Strict mode asks once.
  expect(calls).toHaveLength(1)
  first.unmount()
  await settle()

  const second = await at()
  expect(calls).toHaveLength(2)
  expect(asked(calls[1]!.url)).toEqual(aroundWanted())
  const kept = second.router.state.location.state
  second.unmount()

  const router = createMemoryRouter(routes, { initialEntries: [{ pathname: '/', state: kept }] })
  render(<RouterProvider router={router} />)
  await settle()
  expect(heading()).toBe('Place 42')
  expect(calls).toHaveLength(2)
})

test.each([
  ['nothing', { show: null }],
  ['no ID', { show: { at: AWAY } }],
  ['an ID that is none', { show: { qid: 'Q1,Q2', at: AWAY } }],
  ['no position', { show: { qid: 'Q42' } }],
  ['half a position', { show: { qid: 'Q42', at: { lat: 47.7 } } }],
  ['a position that is text', { show: { qid: 'Q42', at: { lat: '47.7', lon: -122.2 } } }],
  ['a position that is not on the earth', { show: { qid: 'Q42', at: { lat: 470, lon: -122.2 } } }],
  ['the older form', { show: 'Q42' }],
])('showOnTheMap: a step with %s counts as a step with nothing', async (_, state) => {
  const calls = standIn(() => answer(cards(1, 8)))
  const { router } = await open()

  await act(() => router.navigate('/', { state }))
  await settle()

  expect(heading()).toBe('Place 1')
  expect(page()).not.toContain('This could not be loaded')
  expect(calls).toHaveLength(1)
  expect(router.state.location.state).toEqual({ set: sets.lastShown()!.id })
})

/** The text of each heading at the moment it got the focus: what a screen reader reads out. */
function headingsHeard() {
  const heard: (string | null)[] = []
  const listen = (event: FocusEvent) => {
    if (event.target instanceof HTMLHeadingElement) heard.push(event.target.textContent)
  }
  document.addEventListener('focusin', listen)
  return { heard, stop: () => document.removeEventListener('focusin', listen) }
}

test.each([
  ['Try again', 503],
  ['Show the whole region', answer([], 0, 0)],
])('showOnTheMap: after "%s" the place is heard once too, and the focus is on the heading', async (name, first) => {
  const { calls } = await showOnTheMap((n) => [answer(cards(1, 8)), first, undefined][n])
  await click(name)
  const { heard, stop } = headingsHeard()

  places(calls)[2]!.answer(answer(withWanted()))
  await settle()
  stop()

  expect(heading()).toBe('Place 42')
  expect(heard).toEqual(['Place 42'])
  expect(document.activeElement).toBe(title())
})

test('showOnTheMap: a "Try again" that fails too leaves the focus on its button', async () => {
  await showOnTheMap((n) => (n === 0 ? answer(cards(1, 8)) : 503))

  await click('Try again')

  expect(document.activeElement).toBe(named('Try again'))
})

test('showOnTheMap: a "Show the whole region" that fails hands the focus to the heading', async () => {
  await showOnTheMap((n) => [answer(cards(1, 8)), answer([], 0, 0), 503][n])

  await click('Show the whole region')

  expect(document.activeElement).toBe(title())
})

test('a new set leaves nothing busy on the step it was asked from', async () => {
  standIn((_, n) => answer(cards(n * 8 + 1, 8)))
  const { router } = await open()
  await click('Search this area')
  vi.useFakeTimers()

  await act(() => router.navigate(-1))
  act(() => vi.advanceTimersByTime(300))

  expect(named('Search this area').getAttribute('aria-busy')).toBe('false')
  expect(page()).not.toContain('Loading places')
})

/** A screen whose width a test can change, as a reader who turns a phone or zooms does. */
function turnable() {
  let narrow = false
  const listeners = new Set<() => void>()
  vi.stubGlobal('matchMedia', (query: string) => ({
    get matches() {
      return query.includes('max-width') && narrow
    },
    addEventListener: (_: string, listener: () => void) => listeners.add(listener),
    removeEventListener: (_: string, listener: () => void) => listeners.delete(listener),
  }))
  return (next: boolean) =>
    act(() => {
      narrow = next
      listeners.forEach((listener) => listener())
    })
}

test('"Try again" keeps the focus when the screen gets the width of a phone, and back', async () => {
  const turn = turnable()
  standIn(() => 503)
  await open()
  const before = named('Try again')
  act(() => before.focus())

  turn(true)
  expect(named('Try again')).not.toBe(before)
  expect(document.activeElement).toBe(named('Try again'))

  turn(false)
  expect(document.activeElement).toBe(named('Try again'))
})

test('a width that changes gives "Try again" no focus that the reader had taken from it', async () => {
  const turn = turnable()
  standIn(() => 503)
  await open()
  act(() => named('Try again').focus())
  act(() => named('Try again').blur())

  turn(true)

  expect(document.activeElement).toBe(document.body)
})

test('a width that changes gives "Try again" no focus that the reader had taken to the menu and then put nowhere', async () => {
  const turn = turnable()
  standIn(() => 503)
  await open()
  const menu = screen.getByRole('link', { name: 'About' })
  act(() => named('Try again').focus())
  act(() => menu.focus())
  act(() => menu.blur())

  turn(true)

  expect(document.activeElement).toBe(document.body)
})
