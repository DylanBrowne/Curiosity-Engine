import { expect, type Locator, type Page } from '@playwright/test'
import type { PlaceCard } from '../src/api/client.ts'
import { card, grid, standIn, test } from './standin.ts'

// A marker's name starts with its number. No name in the list does.
const markers = (page: Page) => page.getByRole('button', { name: /^\d+ / })
const chosen = (page: Page) => page.getByRole('region', { name: 'The chosen place' })
const heading = (page: Page) => page.getByRole('heading', { level: 1 })
const list = (page: Page) => page.getByRole('region', { name: 'The places' }).getByRole('listitem')
const newPlaces = (page: Page) => page.getByRole('button', { name: 'New places' })
const inList = (page: Page, place: string) =>
  page.getByRole('region', { name: 'The places' }).getByRole('button', { name: new RegExp(`^${place}( ?,|$)`) })
const onMap = (page: Page, place: string) => page.getByRole('button', { name: new RegExp(`^\\d+ ${place}(,|$)`) })

/** The names in the list. Waits until it holds `count` places. */
async function names(page: Page, count = 8): Promise<string[]> {
  await expect(list(page)).toHaveCount(count)
  const texts = await list(page).allTextContents()
  return texts.map((text) => text.replace(/^\d+/, '').replace(', lesser known', ''))
}

/** The names of the next set, once it differs from this one. */
async function after(page: Page, before: string[]): Promise<string[]> {
  await expect(list(page).first()).not.toContainText(before[0]!)
  return names(page)
}

/** Waits until the markers stand still: the map has no event that a reader could see. */
async function rest(page: Page): Promise<void> {
  await page.evaluate(
    () =>
      new Promise<void>((done) => {
        let before = ''
        let same = 0
        const look = () => {
          const now = JSON.stringify(
            [...document.querySelectorAll('button[aria-label]')].map((button) => button.getBoundingClientRect()),
          )
          same = now === before ? same + 1 : 0
          before = now
          if (same >= 30) done()
          else requestAnimationFrame(look)
        }
        requestAnimationFrame(look)
      }),
  )
}

async function open(page: Page, count = 8): Promise<void> {
  await page.goto('/')
  await expect(markers(page)).toHaveCount(count)
  await rest(page)
}

/** The markers that something covers, or that are off the map. Each is scrolled into the window first. */
async function hidden(page: Page, count = 8): Promise<string[]> {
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

const places = (page: Page) =>
  markers(page).evaluateAll((all) =>
    all.map((marker) => {
      const { x, y } = marker.getBoundingClientRect()
      return { x: Math.round(x), y: Math.round(y) }
    }),
  )

/** How far the farthest marker is from where it was. */
async function moved(page: Page, before: { x: number; y: number }[]): Promise<number> {
  const now = await places(page)
  expect(now).toHaveLength(before.length)
  return Math.max(...now.map((one, i) => Math.hypot(one.x - before[i]!.x, one.y - before[i]!.y)))
}

/** Drags the map, starting where no marker and no button is. */
async function drag(page: Page, dx: number, dy: number): Promise<void> {
  const before = await places(page)
  const box = await page.getByRole('region', { name: 'Map of the places' }).boundingBox()
  expect(box).not.toBeNull()
  const from = await page.evaluate(({ x, y, width, height }) => {
    for (let across = 0.5; across < 0.8; across += 0.02) {
      const point = { x: x + width * across, y: y + height * 0.45 }
      if (document.elementFromPoint(point.x, point.y)?.tagName === 'CANVAS') return point
    }
    return null
  }, box!)
  expect(from).not.toBeNull()
  await page.mouse.move(from!.x, from!.y)
  await page.mouse.down()
  await page.mouse.move(from!.x + dx, from!.y + dy, { steps: 10 })
  await page.mouse.up()
  await rest(page)
  expect(await moved(page, before), 'the drag moved the map').toBeGreaterThan(50)
}

/**
 * Lets the stopped clock run for part of a glide to `to`, and fails unless the map is then on its way:
 * moved from where it was, and not there yet.
 */
async function partWay(page: Page, to: { x: number; y: number }[]): Promise<void> {
  const from = await places(page)
  await page.clock.runFor(200)
  expect(await moved(page, from), 'the map began to glide').toBeGreaterThan(10)
  expect(await moved(page, to), 'the map had not arrived').toBeGreaterThan(10)
}

/** Presses Tab until the element has the focus, as a reader without a mouse does. */
async function tabTo(page: Page, target: Locator): Promise<void> {
  for (let press = 0; press < 60; press++) {
    await page.keyboard.press('Tab')
    if (await target.evaluate((element) => element === document.activeElement)) return
  }
  await expect(target).toBeFocused()
}

const sideways = (page: Page) =>
  page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth)

test('opening shows eight places and asks the API once', async ({ page }) => {
  const { asked } = await standIn(page)
  await open(page)

  const [first] = await names(page)
  await expect(heading(page)).toHaveText(first!)
  expect(asked).toHaveLength(1)
  expect(asked[0]).toMatch(/^\/api\/v1\/suggestions\?west=[-\d.]+&south=[\d.]+&east=[-\d.]+&north=[\d.]+$/)
})

test('a place can be chosen on the map and in the list, and the other follows', async ({ page }) => {
  await standIn(page)
  await open(page)
  const [, second, third] = await names(page)

  await onMap(page, second!).click()
  await expect(heading(page)).toHaveText(second!)
  await expect(inList(page, second!)).toHaveAttribute('aria-pressed', 'true')

  await inList(page, third!).click()
  await expect(heading(page)).toHaveText(third!)
  await expect(onMap(page, third!)).toHaveAttribute('aria-pressed', 'true')
  await expect(onMap(page, second!)).toHaveAttribute('aria-pressed', 'false')
})

test('"New places" shows eight that were not shown yet', async ({ page }) => {
  const { asked } = await standIn(page)
  await open(page)
  const before = await names(page)

  await newPlaces(page).click()
  const next = await after(page, before)

  expect(next.filter((name) => before.includes(name))).toEqual([])
  await expect(heading(page)).toHaveText(next[0]!)
  expect(asked[1]).toContain('exclude=')
})

test('back and forward bring the sets without a request', async ({ page }) => {
  const { asked } = await standIn(page)
  await open(page)
  const first = await names(page)
  await newPlaces(page).click()
  const second = await after(page, first)

  await page.goBack()
  expect(await after(page, second)).toEqual(first)
  await page.goForward()
  expect(await after(page, first)).toEqual(second)

  expect(asked).toHaveLength(2)
})

test('a reload keeps the places and the chosen one', async ({ page }) => {
  const { asked } = await standIn(page)
  await open(page)
  const before = await names(page)
  await inList(page, before[2]!).click()

  await page.reload()

  await expect(heading(page)).toHaveText(before[2]!)
  expect(await names(page)).toEqual(before)
  await expect(markers(page)).toHaveCount(8)
  expect(asked).toHaveLength(1)
})

test('the last new places are called so, and then they start over', async ({ page }) => {
  await standIn(page, { places: grid(2, 5) })
  await open(page)

  await newPlaces(page).click()
  await expect(chosen(page).getByText('These are the last new ones here')).toBeVisible()
  await expect(list(page)).toHaveCount(2)

  await newPlaces(page).click()
  await expect(chosen(page).getByText('You have seen them all here, so they start over')).toBeVisible()
  await expect(list(page)).toHaveCount(8)
})

test('a part of the map without places leads to the whole region', async ({ page }) => {
  // Around Tacoma, far south of downtown.
  const { asked } = await standIn(page, { places: grid(3, 4, { lat: 47.25, lon: -122.44, step: 0.03 }) })
  await page.goto('/')

  await expect(page.getByRole('main').getByText('We have no places in this part of the map')).toBeVisible()
  await page.getByRole('button', { name: 'Show the whole region' }).click()

  await expect(markers(page)).toHaveCount(8)
  await rest(page)
  expect(await hidden(page)).toEqual([])
  expect(asked.at(-1)).toBe('/api/v1/suggestions')
})

test('a failing API is said, and "Try again" brings the places', async ({ page }) => {
  const { asked } = await standIn(page, { fail: { api: [0, 2] } })
  const failure = page.getByRole('main').getByText('This could not be loaded')
  const retry = page.getByRole('button', { name: 'Try again' })
  await page.goto('/')

  await expect(failure).toBeVisible()
  await retry.click()
  const first = await names(page)
  await expect(failure).toBeHidden()

  // The places that are there stay.
  await newPlaces(page).click()
  await expect(failure).toBeVisible()
  expect(await names(page)).toEqual(first)
  await retry.click()
  await after(page, first)
  await expect(failure).toBeHidden()
  expect(asked).toHaveLength(4)
})

test('without the map, the list does everything', async ({ page }) => {
  const { asked } = await standIn(page, { fail: { map: true } })
  await page.goto('/')

  await expect(page.getByRole('main').getByText('The map is missing. The places are in the list.')).toBeVisible()
  const before = await names(page)
  await inList(page, before[1]!).click()
  await expect(heading(page)).toHaveText(before[1]!)
  await expect(markers(page)).toHaveCount(0)
  await expect(page.getByRole('button', { name: 'Zoom in' })).toHaveCount(0)

  await newPlaces(page).click()
  await after(page, before)
  // With no map to look at, the same part is asked for again.
  expect(asked[1]!.startsWith(`${asked[0]}&exclude=`)).toBe(true)
})

test('everything works by keyboard alone', async ({ page }) => {
  await standIn(page)
  await open(page)
  const before = await names(page)

  await tabTo(page, inList(page, before[1]!))
  await expect(inList(page, before[1]!)).toHaveCSS('outline-style', 'solid')
  await page.keyboard.press('Enter')
  await expect(heading(page)).toHaveText(before[1]!)

  await page.reload()
  await expect(markers(page)).toHaveCount(8)
  await rest(page)
  await tabTo(page, onMap(page, before[2]!))
  await expect(onMap(page, before[2]!)).toHaveCSS('outline-style', 'solid')
  await page.keyboard.press('Space')
  await expect(heading(page)).toHaveText(before[2]!)

  await tabTo(page, newPlaces(page))
  await page.keyboard.press('Enter')
  await after(page, before)
  await expect(newPlaces(page)).toBeFocused()
})

test('at 360 px nothing scrolls sideways', async ({ page }) => {
  await page.setViewportSize({ width: 360, height: 740 })
  await standIn(page)
  await open(page)
  const before = await names(page)

  await inList(page, before[1]!).click()
  await expect(heading(page)).toHaveText(before[1]!)
  expect(await sideways(page)).toBeLessThanOrEqual(0)
  await newPlaces(page).click()
  await after(page, before)
  expect(await sideways(page)).toBeLessThanOrEqual(0)
})

for (const [width, height] of [[1440, 900], [1024, 768], [390, 844]] as const) {
  test(`no marker lies below a button after "New places", ${width}x${height}`, async ({ page }) => {
    await page.setViewportSize({ width, height })
    await standIn(page)
    await open(page)
    const before = await names(page)

    await newPlaces(page).click()
    await after(page, before)
    await rest(page)

    expect(await hidden(page)).toEqual([])
  })
}

test('afterATranslation: another place shows its own name and hook', async ({ page }) => {
  await standIn(page)
  await open(page)
  const before = await names(page)
  // One with a hook: every fifth of the stand-in has none.
  const other = before.slice(1).find((name) => Number(name.replace('Place ', '')) % 5 !== 0)!

  // As a translation tool does: each text node gives way to a new element with other words.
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
  await expect(heading(page)).toHaveText(`~${before[0]}`)

  // On the map: its names are attributes, which a translation of the text leaves alone.
  await onMap(page, other).click()

  await expect(heading(page)).toHaveText(other)
  await expect(chosen(page).getByText(`Reason ${other.replace('Place ', '')}.`, { exact: true })).toBeVisible()
  await expect(chosen(page)).not.toContainText(before[0]!)
})

for (const { device, stored, color } of [
  { device: 'light', stored: null, color: 'rgb(228, 230, 224)' },
  { device: 'light', stored: 'dark', color: 'rgb(12, 37, 54)' },
  { device: 'dark', stored: 'light', color: 'rgb(228, 230, 224)' },
] as const) {
  test(`theFirstColorIsRight: ${device} device, ${stored ?? 'nothing'} stored`, async ({ page }) => {
    await standIn(page)
    await page.emulateMedia({ colorScheme: device })
    if (stored) {
      await page.addInitScript((appearance) => {
        localStorage.setItem('curiosity.settings.1', JSON.stringify({ appearance }))
      }, stored)
    }
    // The app's script never comes.
    await page.route('**/assets/*.js', () => undefined)

    await page.goto('/', { waitUntil: 'commit' })

    await expect(page.locator('body')).toHaveCSS('background-color', color)
    await expect(page.locator('#root')).toBeEmpty()
  })
}

test('aLongCreditFolds: a long author takes two lines until asked for', async ({ page }) => {
  const artist = 'Anna Maria of the Long Name and the Society of Friends of the Old Harbor Lights, Seattle'
  const place = card(1, { hook: null })
  await page.setViewportSize({ width: 360, height: 740 })
  await standIn(page, { places: [{ ...place, image: { ...place.image!, artist } }] })
  await open(page, 1)
  const author = chosen(page).getByText(artist)
  const credit = author.locator('xpath=..')
  const more = chosen(page).getByRole('button', { name: 'Read more' })
  const height = () => credit.evaluate((element) => element.clientHeight)
  const lines = () =>
    credit.evaluate((element) => element.scrollHeight / parseFloat(getComputedStyle(element).lineHeight))

  await expect(more).toHaveAttribute('aria-expanded', 'false')
  const folded = await height()
  expect(await lines()).toBeGreaterThan(2.5)
  expect(folded).toBeLessThan(50)

  await more.click()
  const less = chosen(page).getByRole('button', { name: 'Read less' })
  await expect(less).toHaveAttribute('aria-expanded', 'true')
  expect(await height()).toBeGreaterThan(folded)

  await less.click()
  await page.setViewportSize({ width: 740, height: 740 })
  await expect(more).toBeHidden()
  await expect(less).toBeHidden()
  await expect(author).toBeVisible()
})

for (const [from, to] of [
  [{ width: 1024, height: 768 }, { width: 768, height: 1024 }],
  [{ width: 390, height: 844 }, { width: 844, height: 390 }],
] as const) {
  test(`noPlaceHidesAfterATurn: ${from.width}x${from.height} turned, then reloaded`, async ({ page }) => {
    await page.setViewportSize(from)
    await standIn(page)
    await open(page)
    expect(await hidden(page)).toEqual([])

    await page.setViewportSize(to)
    await rest(page)
    expect(await hidden(page)).toEqual([])

    await page.reload()
    await expect(markers(page)).toHaveCount(8)
    await rest(page)
    expect(await hidden(page)).toEqual([])
  })
}

test('eachSetKeepsItsPart: going back and forward shows where each set was left', async ({ page }) => {
  await standIn(page)
  // A clock that the test can stop, so that a step surely comes while the map is on its way.
  await page.clock.install()
  await open(page)
  const first = await names(page)
  await drag(page, 150, 90)
  const leftFirst = await places(page)
  await newPlaces(page).click()
  const second = await after(page, first)
  await rest(page)
  await drag(page, -180, -60)
  const leftSecond = await places(page)

  await page.goBack()
  await after(page, second)
  await rest(page)
  expect(await moved(page, leftFirst)).toBeLessThanOrEqual(2)
  await page.goForward()
  await after(page, first)
  await rest(page)
  expect(await moved(page, leftSecond)).toBeLessThanOrEqual(2)

  // Again, but each step comes while the map is still on its way to the one before.
  await page.clock.pauseAt(Date.now() + 60_000)
  await page.goBack()
  await after(page, second)
  await partWay(page, leftFirst)
  await page.goForward()
  await after(page, first)
  await partWay(page, leftSecond)
  await page.goBack()
  await after(page, second)
  await page.clock.resume()
  await rest(page)
  expect(await moved(page, leftFirst)).toBeLessThanOrEqual(2)
  await page.goForward()
  await after(page, first)
  await rest(page)
  expect(await moved(page, leftSecond)).toBeLessThanOrEqual(2)
})

test('noNeedlessScrollbar: a large window holds the whole page', async ({ page }) => {
  await standIn(page)
  await open(page)

  for (const size of [{ width: 1440, height: 900 }, { width: 1920, height: 950 }]) {
    await page.setViewportSize(size)
    await rest(page)
    expect(
      await page.evaluate(() => document.documentElement.scrollHeight - window.innerHeight),
      `${size.width}x${size.height}`,
    ).toBeLessThanOrEqual(0)
  }
})

test('noNeedlessScrollbar: nothing scrolls sideways at any width', async ({ page }) => {
  await standIn(page)
  await open(page)

  for (const width of [360, 390, 768, 900, 1024, 1440, 1920]) {
    await page.setViewportSize({ width, height: 900 })
    await rest(page)
    expect(await sideways(page), `${width} px`).toBeLessThanOrEqual(0)
  }
})

const WORLD_EDGE = { dx: -300, dy: -220 }

/** Drags the map far from where it was: no marker of the set before is left in sight. */
async function wander(page: Page): Promise<void> {
  for (let i = 0; i < 3; i++) await drag(page, WORLD_EDGE.dx, WORLD_EDGE.dy)
}

test('aLateAnswerIsInSight: the map is dragged while the answer waits, or after a failure', async ({ page }) => {
  await standIn(page, { fail: { api: [2] } })
  await open(page)
  let release = () => {}
  const held = new Promise<void>((done) => (release = done))
  let asked = 0
  await page.route('**/api/v1/suggestions?*exclude*', async (route) => {
    if (asked++ === 0) await held
    await route.fallback()
  })
  let before = await names(page)

  await newPlaces(page).click()
  await wander(page)
  release()
  before = await after(page, before)
  await rest(page)
  expect(await hidden(page)).toEqual([])

  await newPlaces(page).click()
  await expect(page.getByRole('button', { name: 'Try again' })).toBeVisible()
  await wander(page)
  await page.getByRole('button', { name: 'Try again' }).click()
  await after(page, before)
  await rest(page)
  expect(await hidden(page)).toEqual([])
})

const storedZoom = (page: Page) =>
  page.evaluate(() => JSON.parse(sessionStorage.getItem('curiosity.sets.1')!).sets.at(-1).view.zoom as number)

test('aSetOfOnePlaceKeepsTheMap: a change of size does not dive to the street', async ({ page }) => {
  await standIn(page, { places: grid(3, 3, { step: 0.03 }) })
  await open(page)
  await newPlaces(page).click()
  await expect(list(page)).toHaveCount(1)
  await rest(page)
  const before = await storedZoom(page)

  await page.setViewportSize({ width: 1300, height: 900 })
  await rest(page)

  expect(Math.abs((await storedZoom(page)) - before)).toBeLessThan(0.5)
  expect(await hidden(page, 1)).toEqual([])
})

test('exploreKeepsWhatWasShown: "Explore" on an older set leaves it there', async ({ page }) => {
  await standIn(page)
  await open(page)
  const first = await names(page)
  await newPlaces(page).click()
  const second = await after(page, first)
  await newPlaces(page).click()
  const third = await after(page, second)
  await page.goBack()
  expect(await after(page, third)).toEqual(second)

  await page.getByRole('link', { name: 'Explore', exact: true }).click()
  await rest(page)
  expect(await names(page)).toEqual(second)
  await page.goBack()
  expect(await after(page, second)).toEqual(first)
  await page.goForward()
  expect(await after(page, first)).toEqual(second)
  await page.goForward()
  expect(await after(page, second)).toEqual(third)
})

test('theMapSaysThatItLoads: a sign stands in its place until it is there', async ({ page }) => {
  await standIn(page)
  let release = () => {}
  const held = new Promise<void>((done) => (release = done))
  await page.route('**/assets/MapView-*.js', async (route) => {
    await held
    await route.fallback()
  })
  await page.goto('/')
  const sign = page.getByRole('main').getByText('Loading the map', { exact: true })

  await expect(sign).toBeVisible()
  release()

  await expect(markers(page)).toHaveCount(8)
  await expect(sign).toHaveCount(0)
})

test('twoPlacesAtOneSpot: both come, and both can be chosen in the list', async ({ page }) => {
  await standIn(page, { places: [card(1), card(2)] })
  await open(page, 2)
  await names(page, 2)

  for (const place of ['Place 2', 'Place 1']) {
    await inList(page, place).click()
    await expect(heading(page)).toHaveText(place)
  }
})

test('aVeryLongName: it stays inside its boxes', async ({ page }) => {
  const long = 'Llanfairpwllgwyngyllgogerychwyrndrobwllllantysiliogogogochdonaudampfschifffahrtsgesellschaft Hall'
  const other = card(2, { location: { lat: 47.62, lon: -122.35 } })
  await standIn(page, { places: [card(1, { label: long }), other] })
  await open(page, 2)

  // The label on the map, which a phone does not show.
  await inList(page, long).click()
  const tag = onMap(page, long).locator('.tag')
  expect(await tag.evaluate((element) => element.scrollWidth - element.clientWidth)).toBeLessThanOrEqual(0)

  await page.setViewportSize({ width: 360, height: 740 })
  await rest(page)
  for (const place of ['Place 2', long]) {
    await inList(page, place).click()
    await expect(heading(page)).toHaveText(place)
    expect(await sideways(page)).toBeLessThanOrEqual(0)
  }
})

type Sides = { west: number; south: number; east: number; north: number }

/** 8 places up to the edges of what was asked. In every other answer the names take two lines. */
function atTheEdges({ west, south, east, north }: Sides, answer: number): PlaceCard[] {
  const spots = [[0, 0], [0.5, 0], [1, 0], [0, 0.5], [1, 0.5], [0, 1], [0.5, 1], [1, 1]] as const
  return spots.map(([across, up], i) => {
    const number = answer * 8 + i + 1
    const long = answer % 2 ? ' and the Old Society of Friends of the Harbor Lights of the North' : ''
    return card(number, {
      label: `Place ${number}${long}`,
      location: { lat: south + (north - south) * up, lon: west + (east - west) * across },
    })
  })
}

const storedView = (page: Page) =>
  page.evaluate(() => {
    const { center, zoom } = JSON.parse(sessionStorage.getItem('curiosity.sets.1')!).sets.at(-1).view
    return { center, zoom }
  })

for (const { width, height, dense } of [
  { width: 1280, height: 720, dense: 1 },
  { width: 1440, height: 900, dense: 2 },
]) {
  test.describe(`${width}x${height}, ${dense} pixels for one`, () => {
    test.use({ viewport: { width, height }, deviceScaleFactor: dense })

    test('newPlacesNeverMoveTheMap: also when the list changes its height', async ({ page }) => {
      // Many clicks, and a large map that a machine without a graphics card draws slowly.
      test.slow()
      await standIn(page)
      let answers = 0
      await page.route('**/api/v1/suggestions?*', (route) => {
        const query = new URL(route.request().url()).searchParams
        const side = (name: string) => Number(query.get(name))
        const sides = { west: side('west'), south: side('south'), east: side('east'), north: side('north') }
        return route.fulfill({ json: { places: atTheEdges(sides, answers++), remaining: 100, total: 200 } })
      })
      await page.goto('/')
      await expect(markers(page)).toHaveCount(8, { timeout: 30_000 })
      await rest(page)
      const before = await storedView(page)
      const listHeights = new Set<number>()
      const mapHeights = new Set<number>()

      for (let click = 1; click <= 12; click++) {
        await newPlaces(page).click()
        await expect(list(page).first()).toContainText(`Place ${click * 8 + 1}`)
        await rest(page)
        listHeights.add((await page.getByRole('region', { name: 'The places', exact: true }).boundingBox())!.height)
        mapHeights.add((await page.getByRole('region', { name: 'Map of the places' }).boundingBox())!.height)
        expect(await storedView(page), `after click ${click}`).toEqual(before)
      }

      expect(listHeights.size, 'the list changed its height').toBeGreaterThan(1)
      expect(mapHeights.size, 'the map changed its height').toBeGreaterThan(1)
    })
  })
}
