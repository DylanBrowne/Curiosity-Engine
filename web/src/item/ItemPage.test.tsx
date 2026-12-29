import { StrictMode } from 'react'
import { act, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { createMemoryRouter } from 'react-router'
import { RouterProvider } from 'react-router/dom'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { sets } from '../explore/sets.ts'
import { routes } from '../routes.tsx'
import { link as step, musicBrainz, neighbor, page, standIn, trail } from '../test-standin.ts'
import { pages } from './pages.ts'

beforeEach(() => {
  pages.clear()
  sets.clear()
})
afterEach(() => {
  vi.useRealTimers()
})

const settle = () => act(async () => {})

async function open(address = '/items/Q1') {
  const router = createMemoryRouter(routes, { initialEntries: [address] })
  render(
    <StrictMode>
      <RouterProvider router={router} />
    </StrictMode>,
  )
  await settle()
  return router
}

async function go(router: Awaited<ReturnType<typeof open>>, to: string | number) {
  await act(() => (typeof to === 'number' ? router.navigate(to) : router.navigate(to)))
  await settle()
}

const heading = () => screen.queryByRole('heading', { level: 1 })
const text = () => document.querySelector('main')!.textContent
const link = (name: string) => screen.queryByRole('link', { name })
const photo = () => screen.queryByRole('img')
const said = () => [...screen.getByRole('status').children].map((one) => one.textContent)

const LESSER = 'Lesser known: we have no story for this one yet'
const NOT_SUGGESTED = "We don't suggest a visit here. It may be private or closed, or we know too little about it."

test('openedPagesAskNothing: back to a page makes no request and shows at once', async () => {
  const calls = standIn((url) => page(Number(url.pathname.split('Q')[1])))
  const router = await open()
  await go(router, '/items/Q2')
  expect(heading()!.textContent).toBe('Place 2')

  vi.useFakeTimers()
  await go(router, -1)

  expect(heading()!.textContent).toBe('Place 1')
  expect(calls).toHaveLength(2)
  act(() => vi.advanceTimersByTime(300))
  expect(text()).not.toContain('Loading the page')
})

test('the way back is there at once, the sign of loading after 300 ms', async () => {
  vi.useFakeTimers()
  const calls = standIn()
  await open()
  expect(link('Map')!.getAttribute('href')).toBe('/')
  expect(heading()).toBe(null)
  act(() => vi.advanceTimersByTime(299))
  expect(text()).not.toContain('Loading the page')

  act(() => vi.advanceTimersByTime(1))
  expect(text()).toContain('Loading the page')

  calls[0]!.answer(page(1))
  await settle()
  expect(heading()!.textContent).toBe('Place 1')
  expect(text()).not.toContain('Loading the page')
  expect(document.title).toBe('Place 1, Curiosity Engine')
})

test('a late answer for a page that was left changes nothing on the screen', async () => {
  const calls = standIn()
  const router = await open()
  await go(router, '/items/Q2')

  calls[1]!.answer(page(2))
  await settle()
  calls[0]!.answer(page(1))
  await settle()

  expect(heading()!.textContent).toBe('Place 2')
})

test('opened at a page, the menu is there from the first drawing and the router has nothing to warn of', async () => {
  standIn()
  const warn = vi.spyOn(console, 'warn')
  render(<RouterProvider router={createMemoryRouter(routes, { initialEntries: ['/items/Q1'] })} />)

  expect(screen.queryByRole('navigation')).not.toBe(null)
  await settle()
  expect(warn).not.toHaveBeenCalled()
  warn.mockRestore()
})

test('a failure of a page that was left is not said', async () => {
  const calls = standIn()
  const router = await open()
  await go(router, '/items/Q2')
  calls[1]!.answer(page(2))
  await settle()
  const before = screen.getByRole('status').lastElementChild

  calls[0]!.answer(503)
  await settle()

  expect(screen.getByRole('status').lastElementChild).toBe(before)
  expect(text()).not.toContain('This could not be loaded')
})

test('the heading that comes after loading gets the focus', async () => {
  const calls = standIn()
  const router = await open('/nothing')
  await go(router, '/items/Q1')
  expect(heading()).toBe(null)

  calls[0]!.answer(page(1))
  await settle()

  expect(document.activeElement).toBe(heading())
})

test.each([
  ['a page', page(1), 'Place 1'],
  ['an unknown item', 404, 'We have no page for this'],
])('%s that is opened by its address and is slow is said when it is there, once', async (_, reply, title) => {
  vi.useFakeTimers()
  const calls = standIn()
  await open()
  act(() => vi.advanceTimersByTime(300))
  expect(said().at(-1)).toBe('Loading the page')
  const before = [...screen.getByRole('status').children]

  calls[0]!.answer(reply)
  await settle()

  const added = [...screen.getByRole('status').children].filter((one) => !before.includes(one))
  expect(added.map((one) => one.textContent)).toEqual([title])
  // The browser starts at the top by itself, so the focus stays.
  expect(document.activeElement).toBe(document.body)
})

test.each([
  ['a page', page(1)],
  ['an unknown item', 404],
])('%s whose heading gets the focus is not said as well', async (_, reply) => {
  const calls = standIn()
  const router = await open('/nothing')
  await go(router, '/items/Q1')
  const before = screen.getByRole('status').lastElementChild

  calls[0]!.answer(reply)
  await settle()

  expect(document.activeElement).toBe(heading())
  expect(screen.getByRole('status').lastElementChild).toBe(before)
})

test('a page that is held is not said when it is gone back to', async () => {
  standIn((url) => page(Number(url.pathname.split('Q')[1])))
  const router = await open()
  await go(router, '/items/Q2')
  const before = screen.getByRole('status').lastElementChild

  await go(router, -1)

  expect(screen.getByRole('status').lastElementChild).toBe(before)
})

test('the heading that comes late leaves the focus where the reader has put it', async () => {
  const calls = standIn()
  const router = await open('/nothing')
  await go(router, '/items/Q1')
  act(() => link('Map')!.focus())

  calls[0]!.answer(page(1))
  await settle()

  expect(document.activeElement).toBe(link('Map'))
  expect(said().at(-1)).toBe('Place 1')
})

test('a page that was opened with the app takes no focus', async () => {
  standIn(() => page(1))

  await open()

  expect(document.activeElement).toBe(document.body)
})

test('threeKindsOfPlace: with a hook', async () => {
  standIn(() => page(1))

  await open()

  expect(heading()!.textContent).toBe('Place 1')
  expect(text()).toContain('Thing number 1')
  expect(text()).toContain('Reason 1.')
  expect(text()).not.toContain(LESSER)
  expect(text()).not.toContain(NOT_SUGGESTED)
  expect(screen.getByRole('button', { name: 'Directions' })).not.toBe(null)
  const show = screen.getByRole('button', { name: 'Show on the map' })
  // No link: its address would be that of the map without this place, also in a new tab.
  expect(show.getAttribute('type')).toBe('button')
  expect(link('Show on the map')).toBe(null)
  expect(show.parentElement).toBe(screen.getByRole('button', { name: 'Directions' }).parentElement)
  expect(photo()!.getAttribute('alt')).toBe('Photo of Place 1')
  expect(document.querySelector('.credit')!.textContent).toBe(
    'Written by AI from Wikipedia, CC BY-SA 4.0. Photo: Painter 1, CC BY 4.0, Wikimedia Commons',
  )
  expect(text()!.endsWith('Names, descriptions and positions from Wikidata')).toBe(true)
  expect(link('Wikidata')!.getAttribute('href')).toBe('https://www.wikidata.org/wiki/Q1')
})

test('threeKindsOfPlace: suggested without a hook', async () => {
  standIn(() => page(1, { hook: null }))

  await open()

  expect(document.querySelector('.hook')!.textContent).toBe('Thing number 1')
  expect(text()).toContain(LESSER)
  expect(screen.getByRole('button', { name: 'Directions' })).not.toBe(null)
})

test.each([
  ['without a hook', { hook: null }],
  ['with a hook too', {}],
])('threeKindsOfPlace: not suggested, %s', async (_, change) => {
  standIn(() => page(1, { suggested: false, ...change }))

  await open()

  expect(text()).toContain(NOT_SUGGESTED)
  expect(text()).toContain('Thing number 1')
  expect(text()).not.toContain('Reason 1.')
  expect(link('Wikipedia')).toBe(null)
  expect(text()).not.toContain(LESSER)
  expect(screen.queryByRole('button', { name: /Directions/ })).toBe(null)
  expect(link('Directions')).toBe(null)
  expect(screen.queryByRole('button', { name: 'Show on the map' })).toBe(null)
})

test('a topic has neither directions nor a line about visiting', async () => {
  standIn(() => page(1, { kind: 'topic', location: null, suggested: false, hook: null }))

  await open()

  expect(text()).toContain('Thing number 1')
  expect(text()).not.toContain(LESSER)
  expect(text()).not.toContain(NOT_SUGGESTED)
  expect(screen.queryByRole('button', { name: /Directions/ })).toBe(null)
  expect(screen.queryByRole('button', { name: 'Show on the map' })).toBe(null)
  expect(text()!.endsWith('Names and descriptions from Wikidata')).toBe(true)
})

test('nothingButAName', async () => {
  standIn(() => page(1, { kind: 'topic', location: null, suggested: false, hook: null, description: null, image: null }))

  await open()

  expect(heading()!.textContent).toBe('Place 1')
  expect(link('Map')).not.toBe(null)
  expect(document.querySelector('.hero')!.textContent).toBe('Place 1')
  expect(photo()).toBe(null)
})

test('a picture that does not load goes away with its credit', async () => {
  standIn(() => page(1))
  await open()

  act(() => {
    photo()!.dispatchEvent(new Event('error'))
  })

  expect(photo()).toBe(null)
  expect(text()).not.toContain('Painter 1')
  expect(link('Wikimedia Commons')).toBe(null)
  expect(text()).toContain('Written by AI from')
})

test('text from the data is never read as HTML', async () => {
  standIn(() => page(1, { label: '<b>bold</b>' }))

  await open()

  expect(heading()!.textContent).toBe('<b>bold</b>')
})

test.each([
  ['the API knows no such item', '/items/Q1', 1],
  ['the address names no item', '/items/abc', 0],
])('unknownItem: %s', async (_, address, requests) => {
  const calls = standIn(() => 404)

  await open(address)

  expect(heading()!.textContent).toBe('We have no page for this')
  expect(link('Go to Explore')!.getAttribute('href')).toBe('/')
  expect(link('Map')).not.toBe(null)
  expect(calls).toHaveLength(requests)
})

test('apiAway: Try again loads the page again', async () => {
  const calls = standIn((_, n) => (n === 0 ? 503 : undefined))
  await open()
  expect(text()).toContain('This could not be loaded')
  expect(said()).toContain('This could not be loaded')
  const button = screen.getByRole('button', { name: 'Try again' })

  await userEvent.click(button)
  await settle()

  expect(calls).toHaveLength(2)
  expect(button.isConnected).toBe(true)
  expect(button.getAttribute('aria-busy')).toBe('true')
  expect(link('Map')).not.toBe(null)
  await userEvent.click(button)
  expect(calls).toHaveLength(2)

  calls[1]!.answer(page(1))
  await settle()

  expect(heading()!.textContent).toBe('Place 1')
  expect(text()).not.toContain('This could not be loaded')
  // The button is gone, so the focus must not be left nowhere.
  expect(document.activeElement).toBe(heading())
})

test('apiAway: a second failure is said again', async () => {
  standIn(() => 500)
  await open()
  const before = screen.getByRole('status').lastElementChild
  const button = screen.getByRole('button', { name: 'Try again' })

  await userEvent.click(button)
  await settle()

  expect(screen.getByRole('status').lastElementChild).not.toBe(before)
  expect(button.getAttribute('aria-busy')).toBe('false')
  expect(document.activeElement).toBe(button)
})

test('a page that could not be loaded has a heading, which gets the focus and is not said as well', async () => {
  const calls = standIn()
  const router = await open('/nothing')
  await go(router, '/items/Q1')
  const before = screen.getByRole('status').lastElementChild

  calls[0]!.answer(503)
  await settle()

  expect(heading()!.textContent).toBe('This could not be loaded')
  expect(document.activeElement).toBe(heading())
  expect(screen.getByRole('status').lastElementChild).toBe(before)
  expect(text()!.split('This could not be loaded')).toHaveLength(2)
  expect(screen.getByRole('button', { name: 'Try again' })).not.toBe(null)
})

test('a page that was opened with the app and failed has the heading too, and says it', async () => {
  const calls = standIn()
  await open()
  const before = [...screen.getByRole('status').children]

  calls[0]!.answer(503)
  await settle()

  expect(heading()!.textContent).toBe('This could not be loaded')
  const added = [...screen.getByRole('status').children].filter((one) => !before.includes(one))
  expect(added.map((one) => one.textContent)).toEqual(['This could not be loaded'])
})

test.each([
  ['a place with places nearby', {}, 'Names, descriptions, positions and distances from Wikidata'],
  ['a place that is not suggested, with places nearby', { suggested: false }, 'Names, descriptions and distances from Wikidata'],
  ['a place that is not suggested, without', { suggested: false, nearby: [] }, 'Names and descriptions from Wikidata'],
  ['a suggested place without places nearby', { nearby: [] }, 'Names, descriptions and positions from Wikidata'],
])('the credit of Wikidata names what the page shows: %s', async (_, change, credit) => {
  standIn(() => page(1, { nearby: [neighbor(2)], ...change }))

  await open()

  expect(document.querySelector('.data')!.textContent).toBe(credit)
})

test('the parts come in their order, and one without content is not there', async () => {
  const source = { name: 'Wikipedia', url: 'https://en.wikipedia.org/wiki/1', license: 'CC-BY-SA-4.0', licenseUrl: null }
  const moment = { kind: 'event', text: 'A show.', title: 'A show', artistName: null, artistQid: null, on: null, source: { ...source, name: 'MusicBrainz', url: 'https://musicbrainz.org/event/1' } }
  standIn((url) => (url.pathname.endsWith('Q1') ? page(1, { music: [moment], summary: { text: 'Long ago.', source }, nearby: [neighbor(2)] }) : page(2)))
  const router = await open()
  const parts = () => screen.queryAllByRole('heading', { level: 2 }).map((one) => one.textContent)

  expect(parts()).toEqual(['Music', 'About', 'Going there', 'Nearby'])

  await go(router, '/items/Q2')
  expect(parts()).toEqual(['Going there'])
})

const recorded = (number: number) => step('recorded_here', 'in', number, musicBrainz(number))

test.each([
  ['only MusicBrainz', { connected: [recorded(2)], trails: [trail(recorded(2), recorded(3))] }, false],
  ['a mixture', { connected: [recorded(2), step('genre', 'out', 3)] }, true],
  ['Wikidata only in a trail', { connected: [recorded(2)], trails: [trail(recorded(2), step('architect', 'out', 3))] }, true],
  ['Wikidata only in a trail that is not shown', { connected: [recorded(2)], trails: [trail(step('architect', 'out', 3))] }, false],
])('the line of Wikidata names connections if it gave one: %s', async (_, change, named) => {
  standIn(() => page(1, change))
  await open()

  expect(document.querySelector('.page > .data')!.textContent).toBe(
    named ? 'Names, descriptions, positions and connections from Wikidata' : 'Names, descriptions and positions from Wikidata',
  )
})
