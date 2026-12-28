// The API and the map service as the browser tests see them. No test uses the network.
import { expect, test as base, type Page as Tab, type Route } from '@playwright/test'
import type { Page, PlaceCard, Places } from '../src/api/client.ts'

const MAP_SERVICE = 'https://tiles.openfreemap.org'
const PICTURES = ['https://upload.wikimedia.org', 'https://thumb.wikimedia.org']
// One dot.
const PICTURE = Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR4nGNgaPj/HwAEhAJ/tT2NYwAAAABJRU5ErkJggg==', 'base64')
// Enough of a style that the app can color it and the map asks for pieces.
const STYLE = {
  version: 8,
  sources: { openmaptiles: { type: 'vector', tiles: [`${MAP_SERVICE}/stand-in/{z}/{x}/{y}.pbf`], maxzoom: 14 } },
  layers: [
    { id: 'background', type: 'background' },
    { id: 'water', type: 'fill', source: 'openmaptiles', 'source-layer': 'water' },
  ],
}

export function card(number: number, change: Partial<PlaceCard> = {}): PlaceCard {
  const license = { license: 'CC BY-SA 4.0', licenseUrl: 'https://creativecommons.org/licenses/by-sa/4.0/' }
  return {
    qid: `Q${number}`,
    label: `Place ${number}`,
    description: `thing number ${number}`,
    location: { lat: 47.608, lon: -122.335 },
    hook: { kind: 'written', text: `Reason ${number}.`, source: { name: 'Wikipedia', url: `https://en.wikipedia.org/wiki/${number}`, ...license } },
    image: {
      artist: `Painter ${number}`,
      credit: null,
      attributionRequired: true,
      originalUrl: `${PICTURES[0]}/${number}.jpg`,
      thumbUrl: `${PICTURES[0]}/${number}-small.jpg`,
      source: { name: 'Wikimedia Commons', url: `https://commons.wikimedia.org/wiki/File:${number}`, ...license },
    },
    source: { name: 'Wikidata', url: `https://www.wikidata.org/wiki/Q${number}`, license: 'CC0-1.0', licenseUrl: null },
    ...change,
  }
}

/** Places in rows and columns around a point. Every fifth is lesser known. */
export function grid(rows: number, columns: number, { lat = 47.608, lon = -122.335, step = 0.008 } = {}): PlaceCard[] {
  return Array.from({ length: rows * columns }, (_, index) => {
    const row = Math.floor(index / columns)
    const column = index % columns
    const location = { lat: lat + (row - (rows - 1) / 2) * step, lon: lon + (column - (columns - 1) / 2) * step }
    return card(index + 1, (index + 1) % 5 ? { location } : { location, hook: null })
  })
}

// Far more than one map shows, so that each part of it has places up to its edges.
const EVERYWHERE = grid(25, 25)

/** 8 of the places, each as far from the others as can be, so that some lie at the edges of what was asked. */
function spread(places: PlaceCard[], first: PlaceCard | undefined): PlaceCard[] {
  const apart = (a: PlaceCard, b: PlaceCard) =>
    Math.hypot(a.location.lat - b.location.lat, a.location.lon - b.location.lon)
  const chosen: PlaceCard[] = first ? [first] : places.slice(0, 1)
  while (chosen.length < 8) {
    let next: PlaceCard | undefined
    // Below any distance, so that a second place at the same spot comes too.
    let far = -1
    for (const place of places) {
      if (chosen.includes(place)) continue
      const nearest = Math.min(...chosen.map((one) => apart(one, place)))
      if (nearest > far) [next, far] = [place, nearest]
    }
    if (!next) break
    chosen.push(next)
  }
  return chosen
}

function suggest(world: PlaceCard[], query: URLSearchParams): Places {
  const side = (name: string, otherwise: number) => Number(query.get(name) ?? otherwise)
  const inside = world.filter(
    ({ location: { lat, lon } }) =>
      lon >= side('west', -180) && lon <= side('east', 180) && lat >= side('south', -90) && lat <= side('north', 90),
  )
  const excluded = new Set(query.get('exclude')?.split(','))
  const fresh = inside.filter((place) => !excluded.has(place.qid))
  const places = spread(fresh, inside.find((place) => place.qid === query.get('include')))
  return { places, remaining: fresh.length - places.length, total: inside.length }
}

// What went wrong in each tab. The test fails if anything is here when it ends.
const problems = new WeakMap<Tab, string[]>()

export const test = base.extend({
  page: async ({ page }, provide) => {
    await provide(page)
    expect(problems.get(page) ?? [], 'requests without a stand-in, and errors of the page').toEqual([])
  },
})

export type StandInOptions = {
  places?: PlaceCard[]
  /** The answers to item requests, by what follows `/items/`. An item request without one fails the test. */
  pages?: Record<string, Page | 'notFound'>
  /** `api` names the requests that get a 503, the first being 0. `map` takes the map's style away. */
  fail?: { api?: number[]; map?: boolean }
}

/** `asked` grows with the path and query of every request to the API. Call it before the page is opened. */
export async function standIn(tab: Tab, { places = EVERYWHERE, pages = {}, fail = {} }: StandInOptions = {}) {
  const asked: string[] = []
  const wrong: string[] = []
  // Failures that a test asked for. The browser writes each to the console, which is no error of the app.
  const failed = new Set<string>()
  problems.set(tab, wrong)

  tab.on('pageerror', (error) => wrong.push(`uncaught: ${error.message}`))
  tab.on('console', (message) => {
    if (message.type() !== 'error' || failed.has(message.location().url)) return
    wrong.push(`console: ${message.text()} ${message.location().url}`)
  })

  // The tests' own server. Anything else on this computer, such as an API that runs, is as far away as the web.
  const own = new URL(base.info().project.use.baseURL ?? '').origin

  const json = (route: Route, body: unknown) =>
    route.fulfill({ json: body, headers: { 'access-control-allow-origin': '*' } })
  const fails = (route: Route, status: number) => {
    failed.add(route.request().url())
    return route.fulfill({ status, headers: { 'access-control-allow-origin': '*' } })
  }

  // On the context, so that what the map's worker asks for comes here too.
  await tab.context().route('**/*', (route) => {
    const url = new URL(route.request().url())
    const unexpected = () => {
      wrong.push(`no stand-in: ${url.href}`)
      return route.abort()
    }
    if (url.origin === own) {
      if (!url.pathname.startsWith('/api/')) return route.continue()
      const number = asked.push(url.pathname + url.search) - 1
      if (fail.api?.includes(number)) return fails(route, 503)
      if (url.pathname === '/api/v1/suggestions') return json(route, suggest(places, url.searchParams))
      const item = pages[url.pathname.replace('/api/v1/items/', '')]
      if (!item) return unexpected()
      return item === 'notFound' ? fails(route, 404) : json(route, item)
    }
    if (url.origin === MAP_SERVICE && url.pathname === '/styles/bright') {
      return fail.map ? fails(route, 500) : json(route, STYLE)
    }
    if (url.origin === MAP_SERVICE && url.pathname.startsWith('/stand-in/')) {
      return route.fulfill({ status: 204, headers: { 'access-control-allow-origin': '*' } })
    }
    if (PICTURES.includes(url.origin)) return route.fulfill({ contentType: 'image/png', body: PICTURE })
    return unexpected()
  })

  return { asked }
}
