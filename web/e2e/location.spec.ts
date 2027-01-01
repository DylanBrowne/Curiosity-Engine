// The reader's location. The browser's part is scripted, or Playwright's own where the real one can do
// it. Every test ends with the proof that the position stayed in the browser.
import { expect, type Page } from '@playwright/test'
import { around as sides } from '../src/geo.ts'
import {
  around, chosenBefore, chosen, comes, grid, heading, hidden, inList, itemPage, list, looked, map, markers, names, newPlaces,
  refuses, rest, scriptedLocation, sideways, standIn, tabTo, test, type StandInOptions,
} from './standin.ts'

// With 6 decimals, so that any trace of it can be found.
const HERE = { lat: 47.652137, lon: -122.350418 }
// Where no places are.
const NOWHERE = { lat: 46.123456, lon: -121.234567 }
// A second spot, that a reader moves to, and one a few steps from the first.
const THERE = { lat: 47.642137, lon: -122.360418 }
const TRACES = ['47.6521', '122.3504', '46.1234', '121.2345', '47.6421', '122.3604', '47.6524', '122.3502']

const OFFER = 'Your browser asks first. Our server gets the area around you, never the exact spot.'
const OPENS_HERE = 'From now on the app opens at your location, if your browser allows it. You can change this in Settings'
const ASKS_AGAIN = 'Your browser wants to ask again before it shares your location, so this is downtown Seattle'
const DENIED = 'This app may not use your location. You can allow it in your browser’s settings for this site'
const NOT_FOUND = 'Your location could not be found'
const NONE_AROUND = 'We have nothing around you yet'
const NOT_LOCATED = 'Your location could not be found, so this is downtown Seattle'
const NOT_ALLOWED = 'This app may not use your location, so this is downtown Seattle. You can allow it in your browser’s settings for this site'
const DOWNTOWN_INSTEAD = 'We have nothing around you yet, so this is downtown Seattle'

// Everything that left the page or was written by it, for each test.
const written = new WeakMap<Page, string[]>()

test.beforeEach(({ page, context }) => {
  const all: string[] = []
  written.set(page, all)
  context.on('request', (request) => all.push(request.url(), JSON.stringify(request.headers()), request.postData() ?? ''))
  page.on('console', (message) => all.push(message.text()))
})

test.afterEach(async ({ page }) => {
  const kept = await page.evaluate(() =>
    [JSON.stringify(localStorage), JSON.stringify(sessionStorage), JSON.stringify(history.state), location.href].join('\n'),
  )
  const found = [...written.get(page)!, kept].join('\n')
  expect(TRACES.filter((trace) => found.includes(trace)), 'traces of the position').toEqual([])
  for (const address of written.get(page)!.filter((one) => one.includes('/api/v1/suggestions'))) {
    for (const [name, value] of new URL(address).searchParams) {
      if (['west', 'south', 'east', 'north'].includes(name)) expect(value, `the side "${name}"`).toMatch(/^-?\d+(\.\d{1,3})?$/)
    }
  }
})

const main = (page: Page) => page.getByRole('main')
const sentence = (page: Page, words: string) => main(page).getByText(words, { exact: true })
const looking = (page: Page) => sentence(page, 'Looking for your location')
const region = (page: Page) => page.getByRole('button', { name: 'Show the whole region' })
const retry = (page: Page) => page.getByRole('button', { name: 'Try again' })
const stored = (page: Page) =>
  page.evaluate(() => (JSON.parse(localStorage.getItem('curiosity.settings.1') ?? '{}') as { location?: string }).location)
const lastSet = (page: Page) =>
  page.evaluate(() => JSON.parse(sessionStorage.getItem('curiosity.sets.1')!).sets.at(-1) as { view: { center: unknown; zoom: number } })
const sidesOf = (address: string) => {
  const query = new URL(address, 'http://app.test').searchParams
  return { west: Number(query.get('west')), south: Number(query.get('south')), east: Number(query.get('east')), north: Number(query.get('north')) }
}

async function open(page: Page, count = 8): Promise<void> {
  await page.goto('/')
  await expect(markers(page)).toHaveCount(count)
  await rest(page)
}

async function start(page: Page, options: StandInOptions = {}, permission: PermissionState = 'prompt') {
  await scriptedLocation(page, permission)
  return standIn(page, options)
}

/** A click on "See what's around you", the browser's yes, and the places around. */
async function see(page: Page, spot = HERE, times = 1): Promise<string[]> {
  const before = await names(page)
  await around(page).click()
  await comes(page, spot, times)
  await another(page, before)
  await rest(page)
  return names(page)
}

/** Waits until the first place of the list is another one. */
const another = (page: Page, before: string[]) => expect.poll(async () => (await names(page))[0]).not.toBe(before[0])

const spots = (page: Page) =>
  markers(page).evaluateAll((all) => all.map((one) => Math.round(one.getBoundingClientRect().x) + ',' + Math.round(one.getBoundingClientRect().y)))

test('the offer stands next to its button, in no more than two lines, and nothing is asked without a click', async ({ page }) => {
  await start(page)
  await open(page)

  await expect(around(page)).toBeVisible()
  const note = sentence(page, OFFER)
  await expect(note).toBeVisible()
  expect(await note.evaluate((element) => element.getBoundingClientRect().height / parseFloat(getComputedStyle(element).lineHeight))).toBeLessThan(3)
  await expect(chosen(page)).not.toContainText('from you')
  expect(await looked(page)).toBe(0)
  expect(await hidden(page)).toEqual([])
})

test('neverAsksWithoutAClick: "always" without a permission opens downtown', async ({ page }) => {
  await chosenBefore(page, { location: 'always' })
  const { asked } = await start(page)

  await open(page)

  expect(asked).toHaveLength(1)
  expect(sidesOf(asked[0]!).south).toBe(47.518)
  expect(await looked(page)).toBe(0)
  await expect(sentence(page, ASKS_AGAIN)).toBeVisible()
  await expect(page.getByRole('status')).toContainText(ASKS_AGAIN)
})

test('a yes for one visit only: the next visit opens downtown without asking, and says why', async ({ page }) => {
  await scriptedLocation(page, 'prompt', true)
  const { asked } = await standIn(page)
  await open(page)
  await see(page)
  await expect(sentence(page, OPENS_HERE)).toBeVisible()

  await page.evaluate(() => sessionStorage.removeItem('curiosity.sets.1'))
  await page.reload()

  await expect(sentence(page, ASKS_AGAIN)).toBeVisible()
  await expect(markers(page)).toHaveCount(8)
  expect(await looked(page)).toBe(0)
  expect(asked).toHaveLength(3)
  expect(sidesOf(asked[2]!).south).toBe(47.518)
  await expect(around(page)).toBeVisible()
  await expect(sentence(page, OFFER)).toBeVisible()
  await rest(page)
  expect(await hidden(page)).toEqual([])
  await around(page).click()
  await expect.poll(() => looked(page)).toBe(1)
})

test('aYesOpensThereFromThenOn: one click, one yes, and the next tab opens there', async ({ page }) => {
  const { asked } = await start(page)
  await open(page)

  const found = await see(page)

  expect(asked).toHaveLength(2)
  expect(sidesOf(asked[1]!)).toEqual(sides(HERE))
  await expect(sentence(page, OPENS_HERE)).toBeVisible()
  await expect(page.getByRole('status')).toContainText(`8 new places. ${OPENS_HERE}`)
  await expect(sentence(page, OFFER)).toHaveCount(0)
  expect(await stored(page)).toBe('always')
  expect(await hidden(page)).toEqual([])

  // A reload keeps the places, and does not look only to show distances.
  await page.reload()
  await expect(markers(page)).toHaveCount(8)
  expect(await names(page)).toEqual(found)
  await expect(chosen(page)).not.toContainText('from you')
  expect(asked).toHaveLength(2)
  expect(await looked(page)).toBe(0)

  // A new tab has no places. No map shows until it is known where.
  await page.evaluate(() => sessionStorage.removeItem('curiosity.sets.1'))
  await page.reload()
  await expect(looking(page)).toBeVisible()
  await expect(map(page)).toHaveCount(0)
  expect(asked).toHaveLength(2)
  await comes(page, HERE)
  await expect(markers(page)).toHaveCount(8)
  await rest(page)
  expect(asked).toHaveLength(3)
  expect(sidesOf(asked[2]!)).toEqual(sides(HERE))
  expect(await hidden(page)).toEqual([])
  await expect(looking(page)).toHaveCount(0)
})

test('whoever chose "When I ask" keeps it', async ({ page }) => {
  await chosenBefore(page, { location: 'ask' })
  await start(page)
  await open(page)

  await see(page)

  expect(await stored(page)).toBe('ask')
  await expect(sentence(page, OPENS_HERE)).toHaveCount(0)
})

test('opensAtTheLocation: with the browser’s own location, one request and no way from downtown', async ({ page, context }) => {
  await context.grantPermissions(['geolocation'])
  await context.setGeolocation({ latitude: HERE.lat, longitude: HERE.lon })
  await chosenBefore(page, { location: 'always' })
  const { asked } = await standIn(page)

  await open(page)

  expect(asked).toHaveLength(1)
  expect(sidesOf(asked[0]!)).toEqual(sides(HERE))
  await expect(chosen(page).getByText(/from you$/)).toBeVisible()
  await expect(sentence(page, 'Distances are straight lines')).toBeVisible()
  expect(await hidden(page)).toEqual([])
})

test('the view that is stored comes from the rounded sides, not from the position', async ({ page }) => {
  // Another spot with the same sides.
  const near = { lat: HERE.lat + 0.0003, lon: HERE.lon + 0.0002 }
  expect(sides(near)).toEqual(sides(HERE))
  await chosenBefore(page, { location: 'always' })
  await start(page, {}, 'granted')
  const views: unknown[] = []

  for (const spot of [HERE, near]) {
    await page.goto('/')
    await comes(page, spot)
    await expect(markers(page)).toHaveCount(8)
    await rest(page)
    views.push((await lastSet(page)).view)
    await page.evaluate(() => sessionStorage.removeItem('curiosity.sets.1'))
  }

  expect(views[1]).toEqual(views[0])
})

test('tooLate: after 3 seconds it opens downtown and says why, and a late position changes nothing', async ({ page }) => {
  await chosenBefore(page, { location: 'always' })
  const { asked } = await start(page, {}, 'granted')
  await page.clock.install()
  await page.goto('/')
  await expect.poll(() => looked(page)).toBe(1)

  await page.clock.runFor(2_500)
  await expect(looking(page)).toBeVisible()
  expect(asked).toHaveLength(0)
  await page.clock.runFor(600)

  await expect(sentence(page, NOT_LOCATED)).toBeVisible()
  await expect(list(page)).toHaveCount(8)
  expect(sidesOf(asked[0]!).south).toBe(47.518)
  await page.evaluate((at) => window.whereabouts.come(at), HERE)
  await expect(chosen(page)).not.toContainText('from you')
  expect(asked).toHaveLength(1)
})

for (const { what, code, said } of [
  { what: 'denied', code: 1, said: NOT_ALLOWED },
  { what: 'notFound', code: 2, said: NOT_LOCATED },
] as const) {
  test(`${what} at opening: downtown, and why`, async ({ page }) => {
    await chosenBefore(page, { location: 'always' })
    const { asked } = await start(page, {}, 'granted')
    await page.goto('/')

    await refuses(page, code)

    await expect(sentence(page, said)).toBeVisible()
    await expect(markers(page)).toHaveCount(8)
    expect(asked).toHaveLength(1)
    expect(sidesOf(asked[0]!).south).toBe(47.518)
  })
}

test('nothingAround at opening: a second request for downtown, and why', async ({ page }) => {
  await chosenBefore(page, { location: 'always' })
  const { asked } = await start(page, {}, 'granted')
  await page.goto('/')

  await comes(page, NOWHERE)

  await expect(sentence(page, DOWNTOWN_INSTEAD)).toBeVisible()
  await expect(markers(page)).toHaveCount(8)
  await rest(page)
  expect(asked).toHaveLength(2)
  expect(sidesOf(asked[0]!)).toEqual(sides(NOWHERE))
  expect(sidesOf(asked[1]!).south).toBe(47.518)
  expect(await hidden(page)).toEqual([])
})

test('nothing around after a click: map and places stay, and the whole region is offered', async ({ page }) => {
  await start(page)
  await open(page)
  const before = await names(page)
  const where = await spots(page)

  await around(page).click()
  await comes(page, NOWHERE)

  await expect(sentence(page, NONE_AROUND)).toBeVisible()
  expect(await names(page)).toEqual(before)
  expect(await spots(page)).toEqual(where)
  expect(await stored(page)).toBeUndefined()
  await region(page).click()
  await another(page, before)
  await expect(sentence(page, NONE_AROUND)).toHaveCount(0)
})

for (const { what, code, said } of [
  { what: 'denied', code: 1, said: DENIED },
  { what: 'notFound', code: 2, said: NOT_FOUND },
] as const) {
  test(`${what} after a click: a sentence that moves nothing, until the next request`, async ({ page }) => {
    const { asked } = await start(page)
    await open(page)
    const before = await names(page)
    const where = await spots(page)

    await around(page).click()
    await refuses(page, code)

    await expect(sentence(page, said)).toBeVisible()
    await rest(page)
    expect(await spots(page)).toEqual(where)
    expect(await names(page)).toEqual(before)
    await expect(around(page)).toHaveAttribute('aria-busy', 'false')
    expect(await stored(page)).toBeUndefined()
    expect(asked).toHaveLength(1)
    // It goes when the next request begins, not only with its answer.
    let release = () => {}
    const held = new Promise<void>((done) => (release = done))
    await page.route('**/api/v1/suggestions?*', async (route) => {
      await held
      await route.fallback()
    })
    await newPlaces(page).click()
    await expect(sentence(page, said)).toHaveCount(0)
    release()
    await another(page, before)
  })
}

test('while the browser asks, 20 seconds are no failure, and a second click does not ask twice', async ({ page }) => {
  const { asked } = await start(page)
  await page.clock.install()
  await page.goto('/')
  await expect(list(page)).toHaveCount(8)

  await around(page).click()
  await around(page).click()
  await page.clock.runFor(20_000)

  await expect(around(page)).toHaveAttribute('aria-busy', 'true')
  await expect(looking(page)).toBeVisible()
  await expect(sentence(page, NOT_FOUND)).toHaveCount(0)
  await comes(page, HERE)
  await expect(sentence(page, OPENS_HERE)).toBeVisible()
  expect(asked).toHaveLength(2)
})

test('"Search this area" while the browser asks gives the search up', async ({ page }) => {
  const { asked } = await start(page)
  await open(page)
  const before = await names(page)
  await around(page).click()
  await expect.poll(() => looked(page)).toBe(1)

  await newPlaces(page).click()
  await another(page, before)
  const next = await names(page)
  await page.evaluate((at) => window.whereabouts.come(at), HERE)

  await expect(around(page)).toHaveAttribute('aria-busy', 'false')
  await expect(looking(page)).toHaveCount(0)
  await expect(chosen(page)).not.toContainText('from you')
  expect(await names(page)).toEqual(next)
  expect(asked).toHaveLength(2)
  expect(await stored(page)).toBeUndefined()
})

test('leaving the screen gives the search up', async ({ page }) => {
  const { asked } = await start(page)
  await open(page)
  const before = await names(page)
  await around(page).click()
  await expect.poll(() => looked(page)).toBe(1)

  await page.getByRole('navigation').getByRole('link', { name: 'Settings' }).click()
  // Only once the other screen is there has Explore been left.
  await expect(heading(page)).toHaveText('Settings')
  await page.evaluate((at) => window.whereabouts.come(at), HERE)
  await page.getByRole('navigation').getByRole('link', { name: 'Explore' }).click()

  await expect(markers(page)).toHaveCount(8)
  expect(await names(page)).toEqual(before)
  expect(asked).toHaveLength(1)
  expect(await stored(page)).toBeUndefined()
})

test('the set around the reader is a step: back to the one before and forward again', async ({ page }) => {
  const { asked } = await start(page)
  await open(page)
  const first = await names(page)
  const found = await see(page)

  await page.goBack()
  await expect(list(page).first()).toContainText(first[0]!)
  expect(await names(page)).toEqual(first)
  await page.goForward()
  await expect(list(page).first()).toContainText(found[0]!)

  expect(await names(page)).toEqual(found)
  expect(asked).toHaveLength(2)
})

test('the map goes to the places around, also if the old view shows them all', async ({ page }) => {
  // All within a few hundred meters of downtown, in sight of both searches.
  await start(page, { places: grid(4, 4, { step: 0.002 }) })
  await open(page)
  const before = (await lastSet(page)).view

  await see(page, THERE)

  await expect.poll(async () => (await lastSet(page)).view.center).not.toEqual(before.center)
})

test('a failing API around the reader is tried again, and then counts as a yes', async ({ page }) => {
  const { asked } = await start(page, { fail: { api: [1] } })
  await open(page)
  const before = await names(page)
  await around(page).click()
  await comes(page, HERE)
  await expect(retry(page)).toBeVisible()
  expect(await stored(page)).toBeUndefined()

  await retry(page).click()

  await another(page, before)
  await expect(sentence(page, OPENS_HERE)).toBeVisible()
  expect(sidesOf(asked[2]!)).toEqual(sides(HERE))
  expect(await stored(page)).toBe('always')
})

test('withNeverThereIsNoButton, and choosing it forgets the position', async ({ page }) => {
  await start(page)
  await open(page)
  await see(page)
  await expect(chosen(page).getByText(/ mi from you$/)).toBeVisible()
  await expect(sentence(page, OPENS_HERE)).toBeVisible()
  const menu = (name: string) => page.getByRole('navigation').getByRole('link', { name })

  await menu('Settings').click()
  await page.getByRole('radio', { name: 'Kilometers' }).check()
  await menu('Explore').click()
  await expect(chosen(page).getByText(/ km from you$/)).toBeVisible()
  // What was promised is no longer true once the reader has chosen otherwise.
  await menu('Settings').click()
  await page.getByRole('radio', { name: 'When I ask' }).check()
  await menu('Explore').click()
  await expect(markers(page)).toHaveCount(8)
  await expect(sentence(page, OPENS_HERE)).toHaveCount(0)
  await page.reload()
  await expect(markers(page)).toHaveCount(8)
  await expect(sentence(page, OPENS_HERE)).toHaveCount(0)
  await menu('Settings').click()
  await page.getByRole('radio', { name: 'Never' }).check()
  await menu('Explore').click()

  await expect(markers(page)).toHaveCount(8)
  await expect(around(page)).toHaveCount(0)
  await expect(sentence(page, OFFER)).toHaveCount(0)
  await expect(sentence(page, OPENS_HERE)).toHaveCount(0)
  await expect(chosen(page)).not.toContainText('from you')
})

test('Settings says that "Always" waits for the browser, and asks nothing itself', async ({ page }) => {
  await start(page)
  await page.goto('/settings')
  const not = sentence(page, 'This works once your browser allows it. It asks after a click on “See what’s around you” on the map.')
  await expect(not).toHaveCount(0)

  await page.getByRole('radio', { name: 'Always' }).check()

  await expect(not).toBeVisible()
  expect(await looked(page)).toBe(0)
})

test('without a map: the button keeps its old name, and the location works', async ({ page }) => {
  await start(page, { fail: { map: true } })
  await page.goto('/')
  await expect(sentence(page, 'The map is missing. The places are in the list.')).toBeVisible()
  await expect(page.getByRole('button', { name: 'New places' })).toBeVisible()
  await expect(sentence(page, OFFER)).toBeVisible()
  const before = await names(page)

  await around(page).click()
  await comes(page, HERE)

  await another(page, before)
  await expect(chosen(page).getByText(/ mi from you$/)).toBeVisible()
})

test('by keyboard alone', async ({ page }) => {
  await start(page)
  await open(page)
  const before = await names(page)

  await tabTo(page, around(page))
  await expect(around(page)).toHaveCSS('outline-style', 'solid')
  await page.keyboard.press('Enter')
  await comes(page, HERE)

  await another(page, before)
  await expect(around(page)).toBeFocused()
  const next = await names(page)
  await tabTo(page, inList(page, next[1]!))
  await page.keyboard.press('Enter')
  await expect(heading(page)).toHaveText(next[1]!)
})

/** Moves the map by dragging it where nothing lies on it. */
async function drag(page: Page, dx: number, dy: number): Promise<void> {
  const box = (await map(page).boundingBox())!
  const from = await page.evaluate(({ x, y, width, height }) => {
    for (let across = 0.5; across < 0.8; across += 0.02) {
      const point = { x: x + width * across, y: y + height * 0.45 }
      if (document.elementFromPoint(point.x, point.y)?.tagName === 'CANVAS') return point
    }
    return null
  }, box)
  await page.mouse.move(from!.x, from!.y)
  await page.mouse.down()
  await page.mouse.move(from!.x + dx, from!.y + dy, { steps: 10 })
  await page.mouse.up()
  await rest(page)
}

test('"Search this area" searches where the map was moved to', async ({ page }) => {
  const { asked } = await start(page)
  await open(page)
  const before = await names(page)

  await drag(page, -250, 150)
  await newPlaces(page).click()
  await another(page, before)

  expect(sidesOf(asked[1]!).west).toBeGreaterThan(sidesOf(asked[0]!).west + 0.02)
  expect(sidesOf(asked[1]!).north).toBeGreaterThan(sidesOf(asked[0]!).north + 0.01)
  expect(await looked(page)).toBe(0)
})

/** A second click of a double click, which the browser counts, at the same spot after a pause. */
async function doubleClick(page: Page, x: number, y: number, pause: number): Promise<void> {
  await page.mouse.click(x, y)
  // The one wait that is a fixed one: it is what a reader's hand does.
  if (pause) await page.waitForTimeout(pause)
  await page.mouse.down({ clickCount: 2 })
  await page.mouse.up({ clickCount: 2 })
}

for (const pause of [0, 60, 200, 400]) {
  test(`a double click on "Show on the map", ${pause} ms apart, does what one click does`, async ({ page }) => {
    await start(page, { pages: { Q313: itemPage(313, { location: grid(25, 25)[312]!.location }) } })
    await page.goto('/items/Q313')
    const button = page.getByRole('button', { name: 'Show on the map' })
    const box = (await button.boundingBox())!
    const length = await page.evaluate(() => history.length)

    await doubleClick(page, box.x + box.width / 2, box.y + box.height / 2, pause)

    await expect(markers(page)).toHaveCount(8)
    await rest(page)
    await expect(page).toHaveURL('/')
    expect(await page.evaluate(() => history.length)).toBe(length + 1)
  })
}

test('quick clicks on "Search this area" and on the zoom buttons count one by one', async ({ page }) => {
  const { asked } = await start(page)
  await open(page)
  const click = async (name: string, clickCount: number) => {
    const box = (await page.getByRole('button', { name }).boundingBox())!
    await page.mouse.move(box.x + box.width / 2, box.y + box.height / 2)
    await page.mouse.down({ clickCount })
    await page.mouse.up({ clickCount })
  }

  await click('Search this area', 1)
  await expect.poll(() => asked.length).toBe(2)
  await expect(page.getByRole('button', { name: 'Search this area' })).toHaveAttribute('aria-busy', 'false')
  await rest(page)
  await click('Search this area', 2)
  await expect.poll(() => asked.length).toBe(3)
  await rest(page)

  const before = (await lastSet(page)).view.zoom
  await click('Zoom in', 1)
  await rest(page)
  await click('Zoom in', 2)
  await expect.poll(async () => (await lastSet(page)).view.zoom).toBeCloseTo(before + 2, 1)
})

/** The sentence stands below the map, no marker is under anything, and nothing reaches sideways. */
async function clear(page: Page, words: string): Promise<void> {
  const said = sentence(page, words)
  await expect(said).toBeVisible()
  await rest(page)
  const below = (await map(page).boundingBox())!
  expect((await said.boundingBox())!.y, `"${words}" is below the map`).toBeGreaterThanOrEqual(below.y + below.height - 1)
  await expect.poll(() => hidden(page), words).toEqual([])
  expect(await sideways(page), words).toBeLessThanOrEqual(0)
}

for (const text of ['normal', 'larger'] as const) {
  test(`at 360 px, ${text} text: every sentence stands below the map and covers no marker`, async ({ page }) => {
    // Several messages, one after the other.
    test.slow()
    await page.setViewportSize({ width: 360, height: 740 })
    await chosenBefore(page, { text })
    await start(page, { fail: { api: [1] } })
    await open(page)
    await clear(page, OFFER)

    await around(page).click()
    await refuses(page, 1)
    await clear(page, DENIED)
    await around(page).click()
    await refuses(page, 2, 2)
    await clear(page, NOT_FOUND)
    await newPlaces(page).click()
    await clear(page, 'This could not be loaded')
    await expect(retry(page)).toBeVisible()
    await around(page).click()
    await comes(page, NOWHERE, 3)
    await clear(page, NONE_AROUND)
    await expect(region(page)).toBeVisible()
  })

  test(`at 360 px, ${text} text: what is said at opening covers no marker either`, async ({ page }) => {
    await page.setViewportSize({ width: 360, height: 740 })
    await chosenBefore(page, { text, location: 'always' })
    await start(page, {}, 'granted')
    await page.goto('/')

    await comes(page, NOWHERE)

    await expect(sentence(page, DOWNTOWN_INSTEAD)).toBeVisible()
    await expect(markers(page)).toHaveCount(8)
    await rest(page)
    expect(await hidden(page)).toEqual([])
    expect(await sideways(page)).toBeLessThanOrEqual(0)
  })
}

for (const [width, height] of [[1440, 900], [1024, 768], [390, 844], [360, 640]] as const) {
  test(`no marker lies under the buttons or the offer at ${width}x${height}, before and after`, async ({ page }) => {
    await page.setViewportSize({ width, height })
    await start(page)
    await open(page)
    await expect.poll(() => hidden(page)).toEqual([])

    await see(page)

    await expect.poll(() => hidden(page)).toEqual([])
    expect(await sideways(page)).toBeLessThanOrEqual(0)
  })
}
