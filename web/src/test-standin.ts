// The API as the tests see it: no network, and each answer comes when the test says so.
import { act, render } from '@testing-library/react'
import { createElement, StrictMode } from 'react'
import { createMemoryRouter } from 'react-router'
import { RouterProvider } from 'react-router/dom'
import { vi } from 'vitest'
import type { NearbyPlaces, Neighbor, Page, PlaceCard, Places } from './api/client.ts'
import { routes } from './routes.tsx'

type Reply = Places | Page | NearbyPlaces | number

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

/** Lets answers arrive and the screen take them in. */
export const settle = () => act(async () => {})

/** The app, opened at an address, as `main.tsx` shows it. */
export async function openApp(address = '/items/Q1') {
  const router = createMemoryRouter(routes, { initialEntries: [address] })
  render(createElement(StrictMode, null, createElement(RouterProvider, { router })))
  await settle()
  return router
}

export async function go(router: Awaited<ReturnType<typeof openApp>>, to: string | number) {
  await act(() => (typeof to === 'number' ? router.navigate(to) : router.navigate(to)))
  await settle()
}
