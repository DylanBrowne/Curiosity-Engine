import { expect, type Locator, type Page } from '@playwright/test'
import type { Neighbor, Page as ItemPage } from '../src/api/client.ts'
import {
  chosen, grid, heading, hidden, inList, itemPage, link, list, markers, names, neighbor, neighbors, newPlaces, rest,
  sideways, standIn, tabTo, test, translate,
} from './standin.ts'

const NOT_SUGGESTED = "We don't suggest a visit here. It may be private or closed, or we know too little about it."
// The places that Explore draws from, and one in their middle for the pages.
const WORLD = grid(25, 25)
const HERE = WORLD[312]!

const source = (name: string) => ({ name, url: 'https://example.org/1', license: 'CC BY-SA 4.0', licenseUrl: 'https://creativecommons.org/licenses/by-sa/4.0/' })
const long = (of: string) => Array.from({ length: 60 }, (_, i) => `${of} sentence ${i + 1} says something.`).join(' ')

const summary = (of: string) => ({ text: long(of), source: source('Wikipedia') })
const topic = (number: number, change: Partial<ItemPage> = {}) =>
  itemPage(number, { kind: 'topic', location: null, suggested: false, hook: null, ...change })
/** The page of the place that lies in the middle of the world. */
const here = (change: Partial<ItemPage> = {}) =>
  itemPage(313, { location: HERE.location, nearby: neighbors(2, 8), nearbyTotal: 8, ...change })

const main = (page: Page) => page.getByRole('main')
const named = (page: Page, name: string) => main(page).getByRole('link', { name, exact: true })
const button = (page: Page, name: string) => page.getByRole('button', { name, exact: true })
const onTheMap = (page: Page) => button(page, 'Show on the map')
const smallMap = (page: Page) => page.getByRole('region', { name: /^Map of .+ and places nearby$/ })
const scrolled = (page: Page) => page.evaluate(() => window.scrollY)

/** The signs of the small map, once it has come to rest. */
async function signs(page: Page, count: number): Promise<Locator> {
  const all = page.locator('.small-map .mark')
  await expect(all).toHaveCount(count)
  await rest(page, '.small-map .mark')
  return all
}

/**
 * How far, in pixels, the worst numbered sign stands from where its place belongs: the signs have to lie
 * to each other as the places do on a map (Web Mercator), at one scale.
 */
async function misplaced(page: Page, places: Neighbor[]): Promise<number> {
  await signs(page, places.length + 1)
  const found = await page.locator('.small-map .mark:not(.here) .plate').all()
  const at: { number: number; x: number; y: number }[] = []
  for (const sign of found) {
    const { x, y, width, height } = (await sign.boundingBox())!
    at.push({ number: Number(await sign.textContent()), x: x + width / 2, y: y + height / 2 })
  }
  const mercator = (lat: number) => (Math.log(Math.tan(Math.PI / 4 + (lat * Math.PI) / 360)) * 180) / Math.PI
  const world = at.map(({ number }) => {
    const { lat, lon } = places[number - 1]!.location
    return { x: lon, y: -mercator(lat) }
  })
  const first = at[0]!
  // The scale, from all signs together, so that no single one sets it.
  const spread = (points: { x: number; y: number }[]) =>
    points.reduce((sum, one) => sum + Math.hypot(one.x - points[0]!.x, one.y - points[0]!.y), 0)
  const scale = spread(at) / spread(world)
  return Math.max(
    ...at.map((one, i) =>
      Math.hypot(one.x - first.x - scale * (world[i]!.x - world[0]!.x), one.y - first.y - scale * (world[i]!.y - world[0]!.y)),
    ),
  )
}

/** The signs that do not lie wholly inside the small map. */
async function outside(page: Page, count: number): Promise<number> {
  const all = await signs(page, count)
  const box = (await page.locator('.small-map').boundingBox())!
  let out = 0
  for (const sign of await all.locator('.plate').all()) {
    const { x, y, width, height } = (await sign.boundingBox())!
    if (x < box.x || y < box.y || x + width > box.x + box.width || y + height > box.y + box.height) out++
  }
  return out
}

test('Explore, a page, a link, a topic and back again, each as it was and without a request', async ({ page }) => {
  const { asked } = await standIn(page, {
    places: grid(2, 4),
    pages: {
      Q1: itemPage(1, { summary: summary('First'), connected: [link('part_of', 'out', 2, 'The second place')], connectedTotal: 1 }),
      Q2: itemPage(2, { connected: [link('genre', 'out', 900, 'A topic')], connectedTotal: 1 }),
      Q900: topic(900),
    },
  })
  await page.goto('/')
  const places = await names(page)
  await inList(page, places[1]!).click()
  await inList(page, 'Place 1').click()

  await named(page, 'Open').click()
  await expect(heading(page)).toHaveText('Place 1')
  // Unfolded, so that "as it was" says more than the text alone.
  await button(page, 'Read more').click()
  // Each page is read once its small map is there, which holds one sign here: the place.
  await signs(page, 1)
  const first = await main(page).textContent()
  await named(page, 'The second place').click()
  await expect(heading(page)).toHaveText('Place 2')
  await signs(page, 1)
  const second = await main(page).textContent()
  await named(page, 'A topic').click()
  await expect(heading(page)).toHaveText('Place 900')
  await expect(onTheMap(page)).toHaveCount(0)

  await page.goBack()
  await expect(heading(page)).toHaveText('Place 2')
  await expect.poll(() => main(page).textContent()).toBe(second)
  await page.goBack()
  await expect(heading(page)).toHaveText('Place 1')
  await expect.poll(() => main(page).textContent()).toBe(first)
  await expect(button(page, 'Read less')).toBeVisible()
  await page.goBack()
  await expect(heading(page)).toHaveText('Place 1')
  expect(await names(page)).toEqual(places)
  await expect(inList(page, 'Place 1')).toHaveAttribute('aria-pressed', 'true')

  expect(asked.map((one) => one.split('?')[0])).toEqual(
    ['/api/v1/suggestions', '/api/v1/items/Q1', '/api/v1/items/Q2', '/api/v1/items/Q900'],
  )
})

test('"Other places nearby" brings others, on the list and on the map, and is no step', async ({ page }) => {
  const { asked } = await standIn(page, {
    pages: { Q313: here({ nearbyTotal: 20 }), Q900: topic(900, { connected: [link('genre', 'in', 313, 'Back to it')] }) },
    nearby: { Q313: neighbors(2, 20) },
  })
  await page.goto('/items/Q900')
  await named(page, 'Back to it').click()
  const rows = main(page).locator('.near li a')
  await expect(rows.first()).toHaveText('Place 2')
  expect(await misplaced(page, neighbors(2, 8))).toBeLessThan(3)

  await button(page, 'Other places nearby').click()

  await expect(rows.first()).toHaveText('Place 10')
  await expect(rows).toHaveCount(8)
  await expect.poll(() => misplaced(page, neighbors(10, 8))).toBeLessThan(3)
  // The signs of before would not pass for these.
  expect(await misplaced(page, neighbors(2, 8))).toBeGreaterThan(20)
  expect(asked.at(-1)).toBe('/api/v1/items/Q313/nearby?exclude=Q2,Q3,Q4,Q5,Q6,Q7,Q8,Q9')
  // Back leaves the page, and coming again finds the new ones without a request.
  await page.goBack()
  await expect(heading(page)).toHaveText('Place 900')
  await page.goForward()
  await expect(rows.first()).toHaveText('Place 10')
  expect(asked).toHaveLength(3)
})

test('a page that is not suggested sends nobody there', async ({ page }) => {
  const visit = { name: null, address: { houseNumber: '1', street: 'Home Street', unit: null, city: 'Seattle', state: 'WA', postcode: null }, website: 'https://home.example.org', wheelchair: 'yes', snapshotAt: null, source: source('© OpenStreetMap contributors') }
  await standIn(page, { pages: { Q313: here({ suggested: false, visit }) } })

  await page.goto('/items/Q313')

  await expect(main(page).getByText(NOT_SUGGESTED)).toBeVisible()
  // The places nearby are there, so the page is.
  await expect(main(page).locator('.near li')).toHaveCount(8)
  await expect(main(page)).not.toContainText('Home Street')
  await expect(named(page, 'Website')).toHaveCount(0)
  await expect(main(page)).not.toContainText('Reason 313.')
  await expect(button(page, 'Directions')).toHaveCount(0)
  await expect(onTheMap(page)).toHaveCount(0)
  await expect(smallMap(page)).toHaveCount(0)
  await expect(named(page, 'Map')).toHaveAttribute('href', '/')
})

test('an unknown item has a page that leads to Explore', async ({ page }) => {
  await standIn(page, { pages: { Q5: 'notFound' } })

  await page.goto('/items/Q5')
  await expect(heading(page)).toHaveText('We have no page for this')
  await named(page, 'Go to Explore').click()

  await expect(markers(page)).toHaveCount(8)
})

test('directions ask which app, and with a remembered one open it at once', async ({ page }) => {
  const { ways } = await standIn(page, { pages: { Q313: here() } })
  await page.goto('/items/Q313')
  const to = `${HERE.location.lat}%2C${HERE.location.lon}`
  const opens = async (target: Locator, address: string) => {
    const tab = page.waitForEvent('popup')
    await target.click()
    const opened = await tab
    await opened.waitForURL(address)
    await opened.close()
  }

  await button(page, 'Directions').click()
  const dialog = page.getByRole('dialog', { name: 'Open directions in' })
  await expect(dialog.getByRole('link')).toHaveText(['Google Maps', 'Apple Maps', 'Waze'])
  expect(ways).toEqual([])
  await opens(dialog.getByRole('link', { name: 'Apple Maps' }), `https://maps.apple.com/directions?destination=${to}`)
  await expect(dialog).toBeHidden()

  await button(page, 'Directions').click()
  await dialog.getByRole('checkbox', { name: 'Remember my choice' }).check()
  await opens(dialog.getByRole('link', { name: 'Waze' }), `https://waze.com/ul?ll=${to}&navigate=yes`)

  await page.reload()
  await opens(named(page, 'Directions in Waze'), `https://waze.com/ul?ll=${to}&navigate=yes`)
  await expect(dialog).toHaveCount(0)
})

test('"Show on the map" shows the place among others, and back and forward ask nothing', async ({ page }) => {
  const { asked } = await standIn(page, { places: WORLD, pages: { Q313: here() } })
  await page.goto('/items/Q313')
  // With its small map, which is part of the page as it was.
  await signs(page, 9)
  const before = await main(page).textContent()

  await onTheMap(page).click()

  await expect(markers(page)).toHaveCount(8)
  await rest(page)
  await expect(heading(page)).toHaveText('Place 313')
  await expect(heading(page)).toBeFocused()
  await expect(inList(page, 'Place 313')).toHaveAttribute('aria-pressed', 'true')
  expect(await hidden(page)).toEqual([])
  expect(asked[1]).toMatch(/^\/api\/v1\/suggestions\?west=.+&north=[\d.]+&include=Q313$/)
  const shown = await names(page)

  await page.goBack()
  await expect(heading(page)).toHaveText('Place 313')
  await expect.poll(() => main(page).textContent()).toBe(before)
  await page.goForward()
  expect(await names(page)).toEqual(shown)
  expect(asked).toHaveLength(2)

  // Further on the map, and back the same way.
  await newPlaces(page).click()
  await expect(list(page).first()).not.toContainText(shown[0]!)
  const next = await names(page)
  await page.goBack()
  await expect(list(page).first()).toContainText(shown[0]!)
  expect(await names(page)).toEqual(shown)
  await expect(inList(page, 'Place 313')).toHaveAttribute('aria-pressed', 'true')
  await page.goBack()
  await expect.poll(() => main(page).textContent()).toBe(before)
  await page.goForward()
  await page.goForward()
  await expect(list(page).first()).toContainText(next[0]!)
  expect(asked).toHaveLength(3)
})

test('a failing API on a page is said, and "Try again" brings the page and then other places', async ({ page }) => {
  const { asked } = await standIn(page, {
    pages: { Q313: here({ nearbyTotal: 20 }) },
    nearby: { Q313: neighbors(2, 20) },
    fail: { api: [0, 2] },
  })
  await page.goto('/items/Q313')

  await expect(heading(page)).toHaveText('This could not be loaded')
  await button(page, 'Try again').click()
  await expect(heading(page)).toHaveText('Place 313')

  const rows = main(page).locator('.near li a')
  await button(page, 'Other places nearby').click()
  await expect(main(page).getByText('This could not be loaded')).toBeVisible()
  await expect(rows.first()).toHaveText('Place 2')
  await button(page, 'Try again').click()
  await expect(rows.first()).toHaveText('Place 10')
  await expect(main(page).getByText('This could not be loaded')).toBeHidden()
  expect(asked).toHaveLength(4)
})

for (const width of [1440, 390]) {
  test(`every sign lies inside the small map at ${width} px`, async ({ page }) => {
    await page.setViewportSize({ width, height: 844 })
    // Far apart, so that the signs reach the edges of what is fitted.
    const near = [[0.03, 0], [-0.03, 0], [0, 0.05], [0, -0.05], [0.02, 0.04], [-0.02, -0.04]].map(([up = 0, across = 0], i) =>
      neighbor(i + 2, { location: { lat: HERE.location.lat + up, lon: HERE.location.lon + across } }),
    )
    await standIn(page, { pages: { Q313: here({ nearby: near, nearbyTotal: near.length }) } })

    await page.goto('/items/Q313')

    expect(await outside(page, near.length + 1)).toBe(0)
  })

  test(`theBottomStaysTheBottom: back to the foot of a page with a cut text, at ${width} px`, async ({ page }) => {
    await page.setViewportSize({ width, height: 844 })
    await standIn(page, {
      pages: {
        Q313: here({ summary: summary('Long'), connected: [link('genre', 'out', 900, 'A topic')], connectedTotal: 1 }),
        Q900: topic(900),
      },
    })
    await page.goto('/items/Q313')
    await expect(button(page, 'Read more')).toBeVisible()
    await signs(page, 9)
    const bottom = () => page.evaluate(() => document.documentElement.scrollHeight - window.innerHeight)
    await page.evaluate(() => window.scrollTo({ top: document.documentElement.scrollHeight, behavior: 'instant' }))
    const left = await scrolled(page)
    expect(left).toBe(await bottom())

    await expect(named(page, 'A topic')).toBeInViewport()
    // Not by the mouse, which would first scroll a link out from under the menu of the phone.
    await named(page, 'A topic').dispatchEvent('click')
    await expect(heading(page)).toHaveText('Place 900')
    await page.goBack()
    await expect(heading(page)).toHaveText('Place 313')
    await signs(page, 9)

    expect(await scrolled(page)).toBe(left)
  })
}

test('without the map, the page has everything else', async ({ page }) => {
  await standIn(page, { pages: { Q313: here() }, fail: { map: true } })

  await page.goto('/items/Q313')

  await expect(main(page).getByText('The map is missing. The places are in the list.')).toBeVisible()
  await expect(main(page).locator('.near li')).toHaveCount(8)
  await expect(button(page, 'Directions')).toBeVisible()
  await expect(onTheMap(page)).toBeVisible()
  await expect(button(page, 'Zoom in')).toHaveCount(0)
  await expect(page.locator('.small-map')).toHaveCount(0)
})

test('afterATranslation: a page still changes what it shows, and a link leads to its own page', async ({ page }) => {
  await standIn(page, {
    pages: {
      Q313: here({ summary: summary('Long'), nearbyTotal: 20, connected: [link('genre', 'out', 900, 'A topic')], connectedTotal: 1 }),
      Q900: topic(900),
    },
    nearby: { Q313: neighbors(2, 20) },
  })
  await page.goto('/items/Q313')
  await expect(heading(page)).toHaveText('Place 313')
  await signs(page, 9)
  await translate(page)
  await expect(heading(page)).toHaveText('~Place 313')

  await button(page, '~Read more').click()
  await expect(button(page, 'Read less')).toBeVisible()
  await button(page, '~Other places nearby').click()
  await expect(main(page).locator('.near li a').first()).toHaveText('Place 10')
  await expect(main(page).locator('.near')).not.toContainText('Place 2')
  await named(page, '~A topic').click()

  await expect(heading(page)).toHaveText('Place 900')
  await expect(main(page)).toContainText('Thing number 900')
  await expect(main(page)).not.toContainText('Place 313')
})

/** What reaches over the right edge. The map draws past its box, which cuts it off. */
const tooWide = (page: Page) =>
  page.evaluate(() =>
    [...document.querySelectorAll('main *')]
      .filter((one) => !one.closest('.map-ground, .maplibregl-marker'))
      .filter((one) => one.getBoundingClientRect().right > document.documentElement.clientWidth + 1)
      .map((one) => one.outerHTML.slice(0, 120)),
  )

test('at 360 px a long name stays inside, in every part, and is never read as HTML', async ({ page }) => {
  await page.setViewportSize({ width: 360, height: 740 })
  // 240 letters without a space.
  const name = (of: string) => `<b>${of.padEnd(240, 'n')}`
  const from = (part: string) => ({ ...source(name(part)), url: `https://example.org/${part}` })
  const about = here()
  const full = here({
    label: name('label'),
    description: name('description'),
    hook: { kind: 'written', text: name('hook'), source: from('hooksource') },
    image: { ...about.image!, artist: name('artist'), source: { ...from('imagesource'), license: name('license') } },
    music: [{ kind: 'session', on: null, text: name('music'), title: name('title'), artistName: name('player'), artistQid: 'Q900', source: from('musicsource') }],
    summary: { text: `${name('summary')} ${long('Long')}`, source: from('summarysource') },
    visit: {
      name: null,
      address: { houseNumber: '1', street: name('street'), unit: null, city: name('city'), state: null, postcode: null },
      website: name('website'), wheelchair: 'yes', snapshotAt: '2026-12-01T00:00:00Z', source: from('osm'),
    },
    nearby: [neighbor(2, { item: { ...neighbor(2).item, label: name('near') }, hook: { kind: 'written', text: name('nearhook'), source: from('nearsource') } })],
    nearbyTotal: 1,
    connected: [link('genre', 'out', 900, name('link'))],
    connectedTotal: 1,
    trails: [{ steps: [link('genre', 'out', 900, name('link')), link('part_of', 'out', 901, name('step'))] }],
    books: [{ title: name('book'), authors: [name('author')], firstPublishYear: 1990, relation: 'about_place', source: from('library') }],
    source: from('datasource'),
  })
  await standIn(page, { pages: { Q313: full } })

  await page.goto('/items/Q313')
  await signs(page, 2)

  for (const part of ['label', 'description', 'hook', 'artist', 'license', 'music', 'player', 'summary', 'street', 'website', 'near', 'nearhook', 'link', 'step', 'book', 'author', 'library', 'datasource']) {
    await expect(main(page)).toContainText(name(part))
  }
  await expect(page.locator('main b')).toHaveCount(0)
  expect(await sideways(page)).toBeLessThanOrEqual(0)
  expect(await tooWide(page)).toEqual([])
  // Each one that is clicked is "Read less" from then on.
  const more = button(page, 'Read more')
  await expect(more.first()).toBeVisible()
  while (await more.count()) await more.first().click()
  expect(await sideways(page)).toBeLessThanOrEqual(0)
  expect(await tooWide(page)).toEqual([])
})

test('at 360 px nothing on a page scrolls sideways', async ({ page }) => {
  await page.setViewportSize({ width: 360, height: 740 })
  await standIn(page, {
    pages: { Q313: here({ summary: summary('Long'), nearbyTotal: 20, connected: [link('genre', 'out', 900)], connectedTotal: 3 }) },
  })
  await page.goto('/items/Q313')
  await signs(page, 9)

  expect(await sideways(page)).toBeLessThanOrEqual(0)
  expect(await tooWide(page)).toEqual([])
  await button(page, 'Directions').click()
  expect(await sideways(page)).toBeLessThanOrEqual(0)
})

test('pages work by keyboard alone', async ({ page }) => {
  await standIn(page, {
    places: WORLD,
    pages: { Q313: here({ connected: [link('genre', 'out', 900, 'A topic')], connectedTotal: 1 }), Q900: topic(900) },
  })
  await page.goto('/items/Q313')
  await expect(heading(page)).toHaveText('Place 313')

  await tabTo(page, button(page, 'Directions'))
  await expect(button(page, 'Directions')).toHaveCSS('outline-style', 'solid')
  await page.keyboard.press('Enter')
  await expect(page.getByRole('dialog').getByRole('link', { name: 'Google Maps' })).toBeFocused()
  await page.keyboard.press('Escape')
  await expect(button(page, 'Directions')).toBeFocused()

  await tabTo(page, named(page, 'A topic'))
  await page.keyboard.press('Enter')
  await expect(heading(page)).toHaveText('Place 900')
  await expect(heading(page)).toBeFocused()
  await page.goBack()
  await expect(heading(page)).toHaveText('Place 313')

  await tabTo(page, onTheMap(page))
  await expect(onTheMap(page)).toHaveCSS('outline-style', 'solid')
  await page.keyboard.press('Enter')
  await expect(chosen(page).getByRole('heading', { level: 1 })).toHaveText('Place 313')
  await expect(heading(page)).toBeFocused()
  await tabTo(page, named(page, 'Open'))
  await page.keyboard.press('Enter')
  await expect(heading(page)).toHaveText('Place 313')
})

test('a small map whose script could not be loaded comes with the next page', async ({ page }) => {
  const near = neighbors(2, 2)
  const { mend } = await standIn(page, { pages: { Q1: itemPage(1, { nearby: near, nearbyTotal: 2 }), Q2: itemPage(2) }, fail: { script: 'SmallMap' } })
  await page.goto('/items/Q1')
  await expect(page.getByRole('main').getByText('The map is missing. The places are in the list.').first()).toBeVisible()
  mend()

  await page.getByRole('list').getByRole('link', { name: 'Place 2', exact: true }).click()

  await expect(heading(page)).toHaveText('Place 2')
  await expect(page.locator('.small-map .mark')).toHaveCount(1)
})

test('a double click on "Directions" at 360 px asks, and opens no app', async ({ page, context }) => {
  await page.setViewportSize({ width: 360, height: 740 })
  const { ways } = await standIn(page, { pages: { Q313: itemPage(313) } })
  await page.goto('/items/Q313')
  const opener = page.getByRole('button', { name: 'Directions' })
  const app = page.getByRole('dialog').getByRole('link', { name: 'Google Maps' })
  const middle = async (of: Locator) => {
    const box = (await of.boundingBox())!
    return { x: box.x + box.width / 2, y: box.y + box.height / 2 }
  }

  // The opener is scrolled under the spot where the dialog will have "Google Maps".
  await opener.click()
  const target = await middle(app)
  await page.getByRole('dialog').getByRole('button', { name: 'Cancel' }).click()
  await page.evaluate((by) => window.scrollBy(0, by), (await middle(opener)).y - target.y)
  const box = (await opener.boundingBox())!
  const x = Math.min(Math.max(target.x, box.x + 5), box.x + box.width - 5)
  expect(Math.abs((await middle(opener)).y - target.y), 'the two lie on each other').toBeLessThan(10)

  await page.mouse.dblclick(x, target.y)

  await expect(page.getByRole('dialog')).toBeVisible()
  expect(context.pages()).toHaveLength(1)
  expect(ways).toEqual([])
})
