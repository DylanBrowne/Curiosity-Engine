// The API as the tests see it: no network, and each answer comes when the test says so.
import { act, render, screen } from '@testing-library/react'
import { createElement, StrictMode } from 'react'
import { createMemoryRouter } from 'react-router'
import { RouterProvider } from 'react-router/dom'
import { vi } from 'vitest'
import type { Book, Link, NearbyPlaces, Neighbor, Page, PlaceCard, PlacePositions, Places, Source, Trail } from './api/client.ts'
import { announcements, subscribe } from './frame/announce.ts'
import { routes } from './routes.tsx'
import { stillOpen } from './test-open-requests.ts'
import { words } from './words.ts'

type Reply = Places | Page | NearbyPlaces | PlacePositions | number

export type Call = { url: URL; signal: AbortSignal; answer(reply: Reply): void }

/** `auto` answers at once. A request it has no answer for stays open until the test answers it. */
export function standIn(auto: (url: URL, number: number) => Reply | undefined = () => undefined) {
  const calls: Call[] = []
  vi.stubGlobal('fetch', (address: string, init: { signal: AbortSignal }) => {
    return new Promise((resolve, reject) => {
      const answer = (reply: Reply) =>
        resolve({
          status: typeof reply === 'number' ? reply : 200,
          text: () => Promise.resolve(JSON.stringify(reply)),
        })
      const url = new URL(address, 'http://app.test')
      init.signal.addEventListener('abort', () => reject(init.signal.reason))
      calls.push({ url, signal: init.signal, answer })
      // Nothing to one that is answered already.
      stillOpen(() => reject(new Error('the test has ended')))
      const reply = auto(url, calls.length - 1)
      if (reply !== undefined) answer(reply)
    })
  })
  return calls
}

export function card(number: number, change: Partial<PlaceCard> = {}): PlaceCard {
  const source = { name: 'Wikipedia', url: `https://en.wikipedia.org/wiki/${number}`, license: 'CC-BY-SA-4.0', licenseUrl: 'https://creativecommons.org/licenses/by-sa/4.0/' }
  return {
    qid: `Q${number}`,
    label: `Place ${number}`,
    description: `thing number ${number}`,
    location: { lat: 47.6, lon: -122.33 },
    hook: { kind: 'written', text: `Reason ${number}.`, source },
    image: {
      artist: `Painter ${number}`,
      credit: null,
      attributionRequired: true,
      originalUrl: `https://upload.wikimedia.org/${number}.jpg`,
      thumbUrl: `https://upload.wikimedia.org/${number}-small.jpg`,
      source: { name: 'Wikimedia Commons', url: `https://commons.wikimedia.org/wiki/File:${number}`, license: 'CC BY 4.0', licenseUrl: 'https://creativecommons.org/licenses/by/4.0/' },
    },
    source: { name: 'Wikidata', url: `https://www.wikidata.org/wiki/Q${number}`, license: 'CC0-1.0', licenseUrl: null },
    ...change,
  }
}

export const cards = (from: number, count: number) => Array.from({ length: count }, (_, i) => card(from + i))

export const answer = (places: PlaceCard[], remaining = 100, total = 200): Places => ({ places, remaining, total })

/** The page of a place with a hook and a picture, without links. */
export function page(number: number, change: Partial<Page> = {}): Page {
  const { location, ...about } = card(number)
  return {
    ...about,
    kind: 'place',
    location,
    suggested: true,
    summary: null,
    visit: null,
    books: [],
    connected: [],
    connectedTotal: 0,
    music: [],
    nearby: [],
    nearbyTotal: 0,
    trails: [],
    ...change,
  }
}

/** A place nearby, `number` hundred meters away. */
export function neighbor(number: number, change: Partial<Neighbor> = {}): Neighbor {
  const { qid, label, description, location, hook } = card(number)
  return { item: { qid, label, description, kind: 'place', hasContent: true }, location, hook, distanceMeters: number * 100, ...change }
}

export const neighbors = (from: number, count: number) => Array.from({ length: count }, (_, i) => neighbor(from + i))

export const wikidata = (number: number): Source => ({ name: 'Wikidata', url: `https://www.wikidata.org/wiki/Q${number}`, license: 'CC0-1.0', licenseUrl: null })

export const musicBrainz = (number: number): Source => ({ name: 'MusicBrainz', url: `https://musicbrainz.org/release/${number}`, license: 'CC0-1.0', licenseUrl: null })

/** A link to "Item `number`", from Wikidata unless said otherwise. */
export function link(relation: string, direction: string, number: number, source: Source = wikidata(number)): Link {
  const item = { qid: `Q${number}`, label: `Item ${number}`, description: null, kind: 'topic', hasContent: false }
  return { relation, direction, item, source }
}

export const trail = (...steps: Link[]): Trail => ({ steps })

export function book(number: number, change: Partial<Book> = {}): Book {
  return {
    title: `Book ${number}`,
    authors: [`Author ${number}`],
    firstPublishYear: 1990 + number,
    relation: 'about_place',
    source: { name: 'Open Library', url: `https://openlibrary.org/works/OL${number}W`, license: 'CC0-1.0', licenseUrl: null },
    ...change,
  }
}

/** The elements that hold text beside elements, which a browser's translation cannot take. */
export function mixed(within: Element): string[] {
  return [within, ...within.querySelectorAll('*')]
    .filter((one) => one.children.length > 0 && [...one.childNodes].some((node) => node.nodeType === Node.TEXT_NODE))
    .map((one) => one.outerHTML)
}

/**
 * The latest announcement. That a map is loading comes on its own, whenever 300 ms have passed, as
 * the map of the tests never gets ready.
 */
export const lastSaid = () =>
  [...screen.getByRole('status').children].filter((one) => one.textContent !== words.map.loading).at(-1)

/**
 * As on a slow machine: the time of the signs of loading runs out right when `result` is said, before
 * the screen has taken them away. Call it with fake timers that were there before the signs.
 */
export function slowAfter(result: string) {
  const stop = subscribe(() => {
    if (announcements().at(-1)?.text !== result) return
    stop()
    vi.advanceTimersByTime(300)
  })
}

/** Lets answers arrive and the screen take them in. */
export const settle = () => act(async () => {})

/** The app, opened at an address, as `main.tsx` shows it. */
export async function openApp(address = '/items/Q1') {
  const router = createMemoryRouter(routes, { initialEntries: [address] })
  render(createElement(StrictMode, null, createElement(RouterProvider, { router })))
  await settle()
  return router
}

export async function go(router: Awaited<ReturnType<typeof openApp>>, to: string | number | { pathname: string; state: unknown }) {
  await act(() => {
    if (typeof to === 'number') return router.navigate(to)
    if (typeof to === 'string') return router.navigate(to)
    return router.navigate(to.pathname, { state: to.state })
  })
  await settle()
}
