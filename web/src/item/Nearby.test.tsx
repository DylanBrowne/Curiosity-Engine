import { act, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, expect, test, vi } from 'vitest'
import type { NearbyPlaces, Neighbor, Page } from '../api/client.ts'
import { settings } from '../settings/settings.ts'
import { go, lastSaid, neighbor, neighbors, openApp, page, settle, slowAfter, standIn } from '../test-standin.ts'
import { pages } from './pages.ts'

beforeEach(() => {
  pages.clear()
  localStorage.clear()
  settings.reset()
  settings.set({ distances: 'km' })
})

const nearby = () => screen.queryByRole('heading', { name: 'Nearby' })?.closest('section') ?? null
const items = () => within(nearby()!).getAllByRole('listitem')
const names = () => items().map((one) => within(one).getByRole('link').textContent)
const credit = () => nearby()!.querySelector('.credit')!
const other = () => screen.queryByRole('button', { name: 'Other places nearby' })
const said = () => lastSaid()?.textContent
const excluded = (url: URL) => url.searchParams.get('exclude')?.split(',') ?? []
const answer = (places: Neighbor[], remaining = 4, total = 20): NearbyPlaces => ({ places, remaining, total })
const START_OVER = 'You have seen them all here, so they start over'

/** The page of a place with 3 places nearby out of 20, and whatever the test answers to requests for others. */
async function show(change: Partial<Page> = {}) {
  const calls = standIn((url) =>
    url.pathname === '/api/v1/items/Q1' ? page(1, { nearby: neighbors(2, 3), nearbyTotal: 20, ...change }) : undefined,
  )
  const router = await openApp()
  return { calls, router }
}

async function press(name = 'Other places nearby') {
  await userEvent.click(screen.getByRole('button', { name }))
  await settle()
}

test('nearby: number, name, distance, hook or the lesser known line', async () => {
  await show({ nearby: [neighbor(2), neighbor(3, { hook: null })] })

  expect(items()[0]!.querySelector('.plate')!.textContent).toBe('1')
  expect(items()[1]!.querySelector('.plate')!.textContent).toBe('2')
  expect(items()[1]!.querySelector('.plate')!.classList.contains('lesser')).toBe(true)
  expect(names()).toEqual(['Place 2', 'Place 3'])
  expect(within(items()[0]!).getByRole('link').getAttribute('href')).toBe('/items/Q2')
  expect(items()[0]!.textContent).toContain('200 m')
  expect(items()[0]!.textContent).toContain('Reason 2.')
  expect(items()[1]!.textContent).toContain('Lesser known: we have no story for this one yet')
})

test('nearby: the distance follows the setting at once', async () => {
  await show()

  act(() => settings.set({ distances: 'mi' }))

  expect(items()[0]!.textContent).toContain('0.1 mi')
})

test('nearby: one line of credits with every article and every music hook', async () => {
  const music = { kind: 'music', text: 'A band.', source: { name: 'MusicBrainz', url: 'https://musicbrainz.org/release/4', license: 'CC0-1.0', licenseUrl: null } }

  await show({ nearby: [neighbor(2), neighbor(3), neighbor(4, { hook: music }), neighbor(5, { hook: null })] })

  expect(credit().textContent).toBe(
    'Distances are straight lines. Written by AI from Wikipedia: Place 2, Place 3, CC BY-SA 4.0. From MusicBrainz: Place 4',
  )
  const link = (name: string) => within(credit() as HTMLElement).getByRole('link', { name }).getAttribute('href')
  expect(link('Place 2')).toBe('https://en.wikipedia.org/wiki/2')
  expect(link('Place 3')).toBe('https://en.wikipedia.org/wiki/3')
  expect(link('CC BY-SA 4.0')).toBe('https://creativecommons.org/licenses/by-sa/4.0/')
  expect(link('Place 4')).toBe('https://musicbrainz.org/release/4')
})

test('nearby: without hooks the credit only says how distances are meant', async () => {
  await show({ nearby: [neighbor(2, { hook: null })] })

  expect(credit().textContent).toBe('Distances are straight lines')
})

test('nearby: no numbers on the page of a place that is not suggested, which has no map', async () => {
  await show({ suggested: false })

  expect(names()).toEqual(['Place 2', 'Place 3', 'Place 4'])
  expect(nearby()!.querySelector('.plate')).toBe(null)
})

test('nearby: no part without places nearby', async () => {
  await show({ nearby: [], nearbyTotal: 0 })

  expect(nearby()).toBe(null)
})

test.each([[3, false], [4, true]])('nearby: with %i in total, the button for others is there: %s', async (total, there) => {
  await show({ nearbyTotal: total })

  expect(other() !== null).toBe(there)
})

test('nearby: other places leave out all shown before, replace the list, are no step and are announced', async () => {
  const { calls, router } = await show()
  const before = router.state.location.key
  const button = other()!

  await press()
  expect(calls[1]!.url.pathname).toBe('/api/v1/items/Q1/nearby')
  expect(excluded(calls[1]!.url)).toEqual(['Q2', 'Q3', 'Q4'])
  calls[1]!.answer(answer(neighbors(5, 2)))
  await settle()

  expect(names()).toEqual(['Place 5', 'Place 6'])
  expect(said()).toBe('2 new places')
  expect(router.state.location.key).toBe(before)
  expect(document.activeElement).toBe(button)

  await press()
  expect(excluded(calls[2]!.url)).toEqual(['Q2', 'Q3', 'Q4', 'Q5', 'Q6'])
})

test('nearby: at most 400 are left out, the newest', async () => {
  const { calls } = await show({ nearbyTotal: 900 })
  // Q2 to Q400 have been shown. The held page is told, and two are on the screen: 399 rows there
  // would take longer than a test may.
  act(() => {
    pages.replaceNearby('Q1', neighbors(5, 394))
    pages.replaceNearby('Q1', neighbors(399, 2))
  })
  await press()
  calls[1]!.answer(answer(neighbors(401, 8)))
  await settle()

  await press()

  const left = excluded(calls[2]!.url)
  expect(left).toHaveLength(400)
  expect([left[0], left.at(-1)]).toEqual(['Q9', 'Q408'])
})

test('nearby: after the last ones the next click starts from the beginning and says so', async () => {
  const { calls } = await show()
  await press()
  calls[1]!.answer(answer(neighbors(5, 2), 0))
  await settle()
  expect(document.querySelector('main')!.textContent).not.toContain(START_OVER)

  await press()
  expect(excluded(calls[2]!.url)).toEqual([])
  calls[2]!.answer(answer(neighbors(2, 3)))
  await settle()

  expect(nearby()!.textContent).toContain(START_OVER)
  expect(said()).toBe(`3 new places. ${START_OVER}`)

  await press()
  expect(excluded(calls[3]!.url)).toEqual(['Q2', 'Q3', 'Q4'])
  calls[3]!.answer(answer(neighbors(5, 2)))
  await settle()
  expect(nearby()!.textContent).not.toContain(START_OVER)
})

test('nearby: if all were left out already, it starts over at once', async () => {
  const { calls } = await show()
  await press()
  calls[1]!.answer(answer([], 0))
  await settle()

  expect(excluded(calls[2]!.url)).toEqual([])
  calls[2]!.answer(answer(neighbors(5, 2)))
  await settle()

  expect(names()).toEqual(['Place 5', 'Place 6'])
  expect(nearby()!.textContent).toContain(START_OVER)
})

test('nearby: busy while on its way, and a second click does nothing', async () => {
  const { calls } = await show()
  await press()

  expect(other()!.getAttribute('aria-busy')).toBe('true')
  await press()

  expect(calls).toHaveLength(2)
})

test('nearby: if it fails the list stays, with Try again by the button, and the focus is not lost', async () => {
  const { calls } = await show()
  await press()
  calls[1]!.answer(503)
  await settle()

  expect(names()).toEqual(['Place 2', 'Place 3', 'Place 4'])
  expect(nearby()!.textContent).toContain('This could not be loaded')
  expect(said()).toBe('This could not be loaded')
  expect(document.activeElement).toBe(other())

  await press('Try again')
  expect(screen.getByRole('button', { name: 'Try again' }).getAttribute('aria-busy')).toBe('true')
  calls[2]!.answer(answer(neighbors(5, 2)))
  await settle()

  expect(names()).toEqual(['Place 5', 'Place 6'])
  expect(nearby()!.textContent).not.toContain('This could not be loaded')
  expect(document.activeElement).toBe(other())
})

test('nearby: a link is a new step, and going back shows the same places without a request', async () => {
  const calls = standIn((url) => {
    if (url.pathname === '/api/v1/items/Q1') return page(1, { nearby: neighbors(2, 3), nearbyTotal: 20 })
    if (url.pathname === '/api/v1/items/Q1/nearby') return answer(neighbors(5, 2))
    return page(5)
  })
  const router = await openApp()
  await press()

  await userEvent.click(within(items()[0]!).getByRole('link'))
  await settle()
  expect(screen.getByRole('heading', { level: 1 }).textContent).toBe('Place 5')
  expect(document.activeElement).toBe(screen.getByRole('heading', { level: 1 }))

  await go(router, -1)

  expect(names()).toEqual(['Place 5', 'Place 6'])
  expect(calls).toHaveLength(3)
})

test('nearby: an answer that comes after the reader has left changes the held page and no other', async () => {
  const { calls, router } = await show()
  await press()
  await go(router, '/items/Q2')
  calls[2]!.answer(page(2, { nearby: neighbors(30, 2), nearbyTotal: 20 }))
  await settle()
  // The element, not its words: an earlier test has left the same words there.
  const before = lastSaid()

  calls[1]!.answer(answer(neighbors(5, 2)))
  await settle()

  expect(names()).toEqual(['Place 30', 'Place 31'])
  expect(lastSaid()).toBe(before)
  await go(router, -1)
  expect(names()).toEqual(['Place 5', 'Place 6'])
})

test('nearby: still on its way after leaving and coming back, it asks once', async () => {
  const { calls, router } = await show()
  await press()
  await go(router, '/nothing')
  await go(router, -1)

  expect(other()!.getAttribute('aria-busy')).toBe('true')
  await press()
  expect(calls).toHaveLength(2)

  calls[1]!.answer(answer(neighbors(5, 2)))
  await settle()
  expect(names()).toEqual(['Place 5', 'Place 6'])
})

test.each([
  ['places', answer(neighbors(5, 2)), '2 new places'],
  ['a failure', 503, 'This could not be loaded'],
])('nearby: %s that come to the page after the reader is back on it are announced', async (_, reply, words) => {
  const { calls, router } = await show()
  await press()
  await go(router, '/nothing')
  await go(router, -1)

  const before = lastSaid()

  calls[1]!.answer(reply)
  await settle()

  // A new announcement, not one that was there with the same words.
  expect(lastSaid()).not.toBe(before)
  expect(said()).toBe(words)
})

test('nearby: the sign of loading comes after 300 ms', async () => {
  await show()
  vi.useFakeTimers()
  await act(async () => screen.getByRole('button', { name: 'Other places nearby' }).click())

  act(() => vi.advanceTimersByTime(300))

  expect(nearby()!.textContent).toContain('Loading places')
  vi.useRealTimers()
})

test.each([
  ['places', answer(neighbors(5, 2)), '2 new places'],
  ['a failure', 503, 'This could not be loaded'],
])('nearby: after %s are said, the sign of loading does not speak any more', async (_, reply, words) => {
  const { calls } = await show()
  vi.useFakeTimers()
  await act(async () => screen.getByRole('button', { name: 'Other places nearby' }).click())
  slowAfter(words)

  calls[1]!.answer(reply)
  await settle()

  expect(said()).toBe(words)
  vi.useRealTimers()
})

test('nearby: names from outside are never read as HTML', async () => {
  await show({ nearby: [neighbor(2, { item: { qid: 'Q2', label: '<b>x</b>', description: null, kind: 'place', hasContent: true } })] })

  expect(names()).toEqual(['<b>x</b>'])
  expect(nearby()!.querySelector('b')).toBe(null)
})
