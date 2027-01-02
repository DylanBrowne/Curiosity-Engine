// The API and the map service as the browser tests see them. No test uses the network.
import { expect, test as base, type Locator, type Page, type Route } from '@playwright/test'
import type { Link, NearbyPlaces, Neighbor, Page as ItemPage, PlaceCard, Places } from '../src/api/client.ts'

const MAP_SERVICE = 'https://tiles.openfreemap.org'
const PICTURES = ['https://upload.wikimedia.org', 'https://thumb.wikimedia.org']
// The apps for directions, which are only reached by a click.
const WAYS = ['https://www.google.com', 'https://maps.apple.com', 'https://waze.com']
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
  // The place that was asked for comes, also if it is among those to leave out, as the API does it.
  const places = spread(fresh, inside.find((place) => place.qid === query.get('include')))
  return { places, remaining: fresh.filter((place) => !places.includes(place)).length, total: inside.length }
}

/** The page of a place with a hook and a picture, without links. */
export function itemPage(number: number, change: Partial<ItemPage> = {}): ItemPage {
  const about = card(number)
  return {
    ...about,
    kind: 'place',
    location: about.location,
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

/** A place nearby, at its own spot and `number` hundred meters away. */
export function neighbor(number: number, change: Partial<Neighbor> = {}): Neighbor {
  const { qid, label, description, hook } = card(number)
  // Around the place, so that the small map has something to fit.
  const location = { lat: 47.608 + 0.004 * Math.cos(number), lon: -122.335 + 0.006 * Math.sin(number) }
  return { item: { qid, label, description, kind: 'place', hasContent: true }, location, hook, distanceMeters: number * 100, ...change }
}

export const neighbors = (from: number, count: number) => Array.from({ length: count }, (_, i) => neighbor(from + i))

/** A link to "Item `number`". */
export function link(relation: string, direction: string, number: number, label = `Item ${number}`): Link {
  const item = { qid: `Q${number}`, label, description: null, kind: 'topic', hasContent: true }
  return { relation, direction, item, source: card(number).source }
}

/** The answer about other places nearby: the first 8 of these that are not left out. */
function others(all: Neighbor[], query: URLSearchParams): NearbyPlaces {
  const excluded = new Set(query.get('exclude')?.split(','))
  const fresh = all.filter((one) => !excluded.has(one.item.qid))
  return { places: fresh.slice(0, 8), total: all.length, remaining: Math.max(fresh.length - 8, 0) }
}

// What went wrong in each tab. The test fails if anything is here when it ends.
const problems = new WeakMap<Page, string[]>()

export const test = base.extend({
  page: async ({ page }, provide) => {
    await provide(page)
    expect(problems.get(page) ?? [], 'requests without a stand-in, and errors of the page').toEqual([])
  },
})

export type StandInOptions = {
  places?: PlaceCard[]
  /** The answers to item requests, by what follows `/items/`. An item request without one fails the test. */
  pages?: Record<string, ItemPage | 'notFound'>
  /** All places nearby of an item, for the request for other ones. */
  nearby?: Record<string, Neighbor[]>
  /** `api` names the requests that get a 503, the first being 0. `map` takes the map's style away. */
  /** `script` names a part of the app whose script and style are not there until `mend` is called. */
  fail?: { api?: number[]; map?: boolean; script?: string }
}

/**
 * `asked` grows with the path and query of every request to the API, `ways` with every request to an app
 * for directions. Call it before the page is opened.
 */
export async function standIn(tab: Page, { places = EVERYWHERE, pages = {}, nearby = {}, fail = {} }: StandInOptions = {}) {
  const asked: string[] = []
  const ways: string[] = []
  const wrong: string[] = []
  // Failures that a test asked for. The browser writes each to the console, which is no error of the app.
  const failed = new Set<string>()
  let broken = fail.script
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
      if (broken && url.pathname.startsWith(`/assets/${broken}-`)) return fails(route, 404)
      if (!url.pathname.startsWith('/api/')) return route.continue()
      const number = asked.push(url.pathname + url.search) - 1
      if (fail.api?.includes(number)) return fails(route, 503)
      if (url.pathname === '/api/v1/suggestions') return json(route, suggest(places, url.searchParams))
      if (url.pathname === '/api/v1/suggestions/positions') {
        return json(route, { places: places.map(({ qid, location }) => ({ qid, ...location })) })
      }
      const [qid = '', part] = url.pathname.replace('/api/v1/items/', '').split('/')
      if (part === 'nearby') {
        const all = nearby[qid]
        return all ? json(route, others(all, url.searchParams)) : unexpected()
      }
      const item = part === undefined ? pages[qid] : undefined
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
    if (WAYS.includes(url.origin)) {
      ways.push(url.href)
      return route.fulfill({ contentType: 'text/html', body: '<title>The way</title>' })
    }
    return unexpected()
  })

  const mend = () => void (broken = undefined)

  return { asked, ways, mend }
}

// A marker's name starts with its number. No name in the list does.
/** The signs on the map of the 8 places, which have numbers. */
export const markers = (page: Page) => page.getByRole('button', { name: /^\d+ / })
/** Every sign on a map, also the one of a dot that was clicked. */
export const allSigns = (page: Page) => page.locator('.mark')
export const chosen = (page: Page) => page.getByRole('region', { name: 'The chosen place' })
export const heading = (page: Page) => page.getByRole('heading', { level: 1 })
export const list = (page: Page) => page.getByRole('region', { name: 'The places' }).getByRole('listitem')
export const newPlaces = (page: Page) => page.getByRole('button', { name: 'Search this area' })
export const allPlaces = (page: Page) => page.getByRole('switch', { name: 'All places' })
export const inList = (page: Page, place: string) =>
  page.getByRole('region', { name: 'The places' }).getByRole('button', { name: new RegExp(`^${place}( ?,|$)`) })
export const onMap = (page: Page, place: string) => page.getByRole('button', { name: new RegExp(`^\\d+ ${place}(,|$)`) })

/** The names in the list. Waits until it holds `count` places. */
export async function names(page: Page, count = 8): Promise<string[]> {
  await expect(list(page)).toHaveCount(count)
  const texts = await list(page).allTextContents()
  return texts.map((text) => text.replace(/^\d+/, '').replace(', lesser known', ''))
}

/** Waits until what `signs` finds stands still: the map has no event that a reader could see. */
export async function rest(page: Page, signs = 'button[aria-label]'): Promise<void> {
  await page.evaluate(
    (selector) =>
      new Promise<void>((done) => {
        let before = ''
        let same = 0
        const look = () => {
          const now = JSON.stringify([...document.querySelectorAll(selector)].map((one) => one.getBoundingClientRect()))
          same = now === before ? same + 1 : 0
          before = now
          if (same >= 30) done()
          else requestAnimationFrame(look)
        }
        requestAnimationFrame(look)
      }),
    signs,
  )
}

/** The markers that something covers, or that are off the map. Each is scrolled into the window first. */
export async function hidden(page: Page, count = 8): Promise<string[]> {
  // Without this, markers that are gone would count as none hidden.
  await expect(markers(page)).toHaveCount(count)
  return markers(page).evaluateAll((all) => {
    const found = all.filter((marker) => {
      marker.scrollIntoView({ block: 'center', behavior: 'instant' })
      const { x, y, width, height } = marker.getBoundingClientRect()
      // The middle of the sign and a little to each side. Another marker on top is no cover.
      return [[0, 0], [-8, 0], [8, 0], [0, -8], [0, 8]].some(([dx = 0, dy = 0]) => {
        const top = document.elementFromPoint(x + width / 2 + dx, y + height / 2 + dy)
        return !/^\d+ /.test(top?.closest('button')?.getAttribute('aria-label') ?? '')
      })
    })
    window.scrollTo(0, 0)
    return found.map((marker) => marker.getAttribute('aria-label') ?? '')
  })
}

/** Presses Tab until the element has the focus, as a reader without a mouse does. */
export async function tabTo(page: Page, target: Locator): Promise<void> {
  for (let press = 0; press < 60; press++) {
    await page.keyboard.press('Tab')
    if (await target.evaluate((element) => element === document.activeElement)) return
  }
  await expect(target).toBeFocused()
}

export const sideways = (page: Page) =>
  page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth)

/** As a translation tool does: each text node gives way to a new element with other words. */
export async function translate(page: Page): Promise<void> {
  await page.evaluate(() => {
    const walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT)
    const texts: Node[] = []
    while (walker.nextNode()) if (walker.currentNode.textContent?.trim()) texts.push(walker.currentNode)
    for (const text of texts) {
      const translated = document.createElement('font')
      translated.textContent = `~${text.textContent}`
      text.parentNode?.replaceChild(translated, text)
    }
  })
}

/** The size of text that the reader has set in the browser itself, as Chromium's settings do it. */
export async function browserFont(page: Page, size: number): Promise<void> {
  const session = await page.context().newCDPSession(page)
  await session.send('Page.enable')
  await session.send('Page.setFontSizes', { fontSizes: { standard: size } })
}

/** Stores settings before the app is opened, as an earlier visit did. */
export async function chosenBefore(page: Page, chosen: Record<string, string>): Promise<void> {
  await page.addInitScript((value) => {
    if (!sessionStorage.getItem('stored')) localStorage.setItem('curiosity.settings.1', value)
    sessionStorage.setItem('stored', 'yes')
  }, JSON.stringify(chosen))
}

/** The signs of a small map that lie under its buttons or its credit, or reach off the map. */
export async function hiddenSigns(page: Page, count: number): Promise<string[]> {
  const signs = page.locator('.small-map .mark')
  await expect(signs).toHaveCount(count)
  await rest(page, '.small-map .mark')
  return signs.evaluateAll((all) => {
    const small = document.querySelector('.small-map')!
    const map = small.getBoundingClientRect()
    const covers = [...small.querySelectorAll('.zoom, .map-credit')].map((one) => one.getBoundingClientRect())
    return all.flatMap((mark) => {
      const plate = mark.querySelector('.plate')!.getBoundingClientRect()
      const x = plate.x + plate.width / 2
      const y = plate.y + plate.height / 2
      // The middle of the sign and a little to each side, as for the markers of Explore.
      const bad = [[0, 0], [-8, 0], [8, 0], [0, -8], [0, 8]].some(([dx = 0, dy = 0]) => {
        const at = { x: x + dx, y: y + dy }
        const off = at.x < map.left || at.x > map.right || at.y < map.top || at.y > map.bottom
        return off || covers.some((one) => at.x >= one.left && at.x <= one.right && at.y >= one.top && at.y <= one.bottom)
      })
      return bad ? [mark.textContent || 'the place'] : []
    })
  })
}

/**
 * The texts that reach past the sides of the window. The page clips there, so it would show no sideways
 * scroll. What lies on a map may be out of sight.
 */
export const cutOff = (page: Page) =>
  page.evaluate(() => {
    const out: string[] = []
    const walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT)
    while (walker.nextNode()) {
      const text = walker.currentNode
      const parent = text.parentElement
      if (!text.textContent?.trim() || !parent || parent.closest('.map-ground, .visually-hidden, script')) continue
      const range = document.createRange()
      range.selectNodeContents(text)
      const past = [...range.getClientRects()].some(({ left, right }) => left < -1 || right > document.documentElement.clientWidth + 1)
      if (past) out.push(text.textContent)
    }
    return out
  })

type Spot = { lat: number; lon: number }

declare global {
  interface Window {
    /** The reader's location, as a test scripts it. */
    whereabouts: {
      asked: number
      come(spot: Spot): void
      refuse(code: number): void
      /** The reader changes the permission in the browser's settings. */
      change(state: PermissionState): void
    }
  }
}

/**
 * A location that the test scripts: whether the browser still has to ask, and when a position or a
 * refusal comes. Playwright's own cannot leave the question open. A yes is kept over a reload, as a
 * browser does, unless it is for `once`: then the next load asks again, as the next visit does after
 * "Allow this time". Call it before the page is opened.
 */
export async function scriptedLocation(page: Page, permission: PermissionState = 'prompt', once = false): Promise<void> {
  await page.addInitScript(({ first, once }) => {
    const kept = () => (sessionStorage.getItem('permission') as PermissionState | null) ?? first
    const status = Object.assign(new EventTarget(), { state: kept() })
    const answer = (state: PermissionState) => {
      if (!once) sessionStorage.setItem('permission', state)
      if (status.state === state) return
      status.state = state
      status.dispatchEvent(new Event('change'))
    }
    let latest: { success: PositionCallback; failure: PositionErrorCallback } | undefined
    window.whereabouts = {
      asked: 0,
      change: answer,
      come({ lat, lon }) {
        answer('granted')
        latest!.success({ coords: { latitude: lat, longitude: lon } } as GeolocationPosition)
      },
      refuse(code) {
        if (code === 1) answer('denied')
        latest!.failure({ code } as GeolocationPositionError)
      },
    }
    Object.defineProperty(navigator.permissions, 'query', { value: () => Promise.resolve(status) })
    Object.defineProperty(navigator.geolocation, 'getCurrentPosition', {
      value: (success: PositionCallback, failure: PositionErrorCallback) => {
        window.whereabouts.asked += 1
        latest = { success, failure }
      },
    })
  }, { first: permission, once })
}

/** How often the app has looked for the location since the page was loaded. */
export const looked = (page: Page) => page.evaluate(() => window.whereabouts.asked)

/** The browser gives the position that was asked for. Waits until it was asked for. */
export async function comes(page: Page, spot: Spot, times = 1): Promise<void> {
  await expect.poll(() => looked(page)).toBe(times)
  await page.evaluate((at) => window.whereabouts.come(at), spot)
}

export async function refuses(page: Page, code: 1 | 2, times = 1): Promise<void> {
  await expect.poll(() => looked(page)).toBe(times)
  await page.evaluate((error) => window.whereabouts.refuse(error), code)
}

export const around = (page: Page) => page.getByRole('button', { name: 'See what’s around you' })
export const map = (page: Page) => page.getByRole('region', { name: 'Map of the places' })
