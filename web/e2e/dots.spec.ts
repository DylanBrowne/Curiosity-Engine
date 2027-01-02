// The quiet dots and the two maps, as they are really drawn: read from a picture of the screen.
import { expect, type Page } from '@playwright/test'
import type { PlaceCard } from '../src/api/client.ts'
import { ratio } from '../src/styles/contrast.ts'
import { allPlaces, allSigns, grid, heading, inList, itemPage, markers, neighbors, newPlaces, rest, standIn, tabTo, test } from './standin.ts'

// So far apart that each dot stands alone, and all of them in the part that the map opens with.
const WORLD = grid(9, 9, { step: 0.02 })
const PAGES = Object.fromEntries(WORLD.map((place, index) => [place.qid, itemPage(index + 1, { location: place.location })]))

type Spot = { x: number; y: number }
type Picture = { width: number; height: number; data: number[] }

const north = (lat: number) => Math.log(Math.tan(Math.PI / 4 + (lat * Math.PI) / 360))

async function open(page: Page): Promise<void> {
  await page.goto('/')
  await expect(markers(page)).toHaveCount(8)
  await rest(page)
}

/** All of them, also the one of a dot, which has no number. */
const signs = (page: Page) =>
  allSigns(page).evaluateAll((all) =>
    all.map((mark) => {
      const { x, y, width, height } = mark.getBoundingClientRect()
      return { label: mark.getAttribute('aria-label')!.replace(/^\d+ /, '').replace(/,.*/, ''), x: x + width / 2, y: y + height / 2 }
    }),
  )

/** A place without a sign, which nothing covers, and where it lies: counted from where the signs are. */
async function quiet(page: Page): Promise<{ place: PlaceCard; spot: Spot }> {
  const known = (await signs(page)).map((sign) => ({ ...sign, at: WORLD.find((place) => place.label === sign.label)!.location }))
  const by = (value: (one: (typeof known)[number]) => number) => [...known].sort((a, b) => value(a) - value(b))
  const [west, east] = [by((one) => one.at.lon)[0]!, by((one) => one.at.lon).at(-1)!]
  const [south, top] = [by((one) => one.at.lat)[0]!, by((one) => one.at.lat).at(-1)!]
  const spots = WORLD.filter((place) => !known.some((one) => one.label === place.label)).map((place) => ({
    place,
    spot: {
      x: west.x + ((place.location.lon - west.at.lon) / (east.at.lon - west.at.lon)) * (east.x - west.x),
      y: south.y + ((north(place.location.lat) - north(south.at.lat)) / (north(top.at.lat) - north(south.at.lat))) * (top.y - south.y),
    },
  }))
  const free = await page.evaluate(
    (all) =>
      all.findIndex(({ x, y }) =>
        [[0, 0], [-20, 0], [20, 0], [0, -20], [0, 20]].every(
          ([dx = 0, dy = 0]) => document.elementFromPoint(x + dx, y + dy)?.tagName === 'CANVAS',
        ),
      ),
    spots.map(({ spot }) => spot),
  )
  expect(free, 'a place without a sign that nothing covers').toBeGreaterThanOrEqual(0)
  return spots[free]!
}

/** The pixels around a spot of the screen. */
async function picture(page: Page, { x, y }: Spot, half = 12): Promise<Picture> {
  const clip = { x: Math.round(x) - half, y: Math.round(y) - half, width: 2 * half, height: 2 * half }
  const png = (await page.screenshot({ clip })).toString('base64')
  return page.evaluate(async (encoded) => {
    const image = await createImageBitmap(new Blob([Uint8Array.from(atob(encoded), (one) => one.charCodeAt(0))]))
    const context = new OffscreenCanvas(image.width, image.height).getContext('2d')!
    context.drawImage(image, 0, 0)
    return { width: image.width, height: image.height, data: [...context.getImageData(0, 0, image.width, image.height).data] }
  }, png)
}

const pixel = ({ width, data }: Picture, x: number, y: number) => {
  const at = (y * width + x) * 4
  return `rgb(${data[at]} ${data[at + 1]} ${data[at + 2]})`
}
const middle = (one: Picture) => pixel(one, one.width / 2, one.height / 2)
const corner = (one: Picture) => pixel(one, 1, 1)

/** How wide what has come is, in the row through the middle: other dots may be in the picture too. */
function wideness(before: Picture, after: Picture): number {
  const row = before.height / 2
  const differs = (x: number) =>
    [0, 1, 2].some((part) => {
      const at = (row * before.width + x) * 4 + part
      return Math.abs(before.data[at]! - after.data[at]!) > 12
    })
  let [from, to] = [before.width / 2, before.width / 2]
  while (from > 0 && differs(from - 1)) from--
  while (to < before.width && differs(to)) to++
  return to - from
}

const positionsAsked = (asked: string[]) => asked.filter((path) => path.endsWith('/positions')).length

for (const [what, use] of [
  ['at 1440 px', { viewport: { width: 1440, height: 900 } }],
  ['at 360 px with a finger', { viewport: { width: 360, height: 740 }, hasTouch: true }],
] as const) {
  test.describe(what, () => {
    test.use(use)

    for (const colorScheme of ['light', 'dark'] as const) {
      test(`${colorScheme}: a dot is clearly visible and smaller than a sign, shows its place, and is the same dot afterwards`, async ({ page }) => {
        await page.emulateMedia({ colorScheme, reducedMotion: 'reduce' })
        const { asked } = await standIn(page, { places: WORLD, pages: PAGES })
        await open(page)
        const { place, spot } = await quiet(page)
        const before = await picture(page, spot)
        await expect(allPlaces(page)).not.toBeChecked()
        expect(positionsAsked(asked)).toBe(0)

        await allPlaces(page).click()
        await page.mouse.move(0, 0)
        await expect.poll(async () => ratio(middle(await picture(page, spot)), middle(before))).toBeGreaterThanOrEqual(3)
        const wide = wideness(before, await picture(page, spot))
        const sign = await markers(page).nth(1).locator('.plate').evaluate((plate) => (plate as HTMLElement).offsetWidth)
        expect(wide).toBeGreaterThanOrEqual(6)
        // The sign has an edge of 2px on each side.
        expect(wide).toBeLessThan((sign + 4) / 2)

        const atFirst = await signs(page)
        if (what.includes('finger')) await page.touchscreen.tap(spot.x, spot.y)
        else await page.mouse.click(spot.x, spot.y)
        // Beside the map, which has not moved, with a sign where the dot was.
        await expect(heading(page)).toHaveText(place.label)
        await expect(page).toHaveURL(/\/$/)
        const asShown = async () => {
          await expect(allSigns(page)).toHaveCount(9)
          await rest(page)
          const scrolled = await page.evaluate(() => scrollY)
          const now = (await signs(page)).map((one) => ({ ...one, y: one.y + scrolled }))
          expect(now.map((one) => one.label)).toEqual([...atFirst.map((one) => one.label), place.label])
          for (const [index, one] of [...atFirst, { ...spot }].entries()) {
            expect(Math.hypot(now[index]!.x - one.x, now[index]!.y - one.y), now[index]!.label).toBeLessThan(1.5)
          }
          await expect(allSigns(page).last()).toHaveAttribute('aria-pressed', 'true')
          await expect(page.locator(".legend [aria-pressed='true']")).toHaveCount(0)
        }
        await asShown()

        await page.getByRole('link', { name: 'Open', exact: true }).click()
        await expect(page).toHaveURL(new RegExp(`/items/${place.qid}$`))
        await page.goBack()
        await expect(heading(page)).toHaveText(place.label)
        await asShown()
        await expect(allPlaces(page)).toBeChecked()

        // With another choice it looks as it did.
        await inList(page, atFirst[0]!.label).click()
        await expect(allSigns(page)).toHaveCount(8)
        await page.mouse.move(0, 0)
        await page.evaluate(() => scrollTo(0, 0))
        await expect.poll(async () => ratio(middle(await picture(page, spot)), middle(before))).toBeGreaterThanOrEqual(3)
        expect(positionsAsked(asked)).toBe(1)
      })
    }
  })
}

// The switch came later. Whoever never turns it on has the map as it was without it.
for (const [what, permissions] of [['before the reader gave their location', []], ['after it', ['geolocation']]] as const) {
  test(`the switch takes no room from the map, and nothing lies over it: ${what}`, async ({ page, context }) => {
    await context.grantPermissions([...permissions])
    await page.emulateMedia({ reducedMotion: 'reduce' })
    await standIn(page, { places: WORLD })
    const without = await context.newPage()
    await standIn(without, { places: WORLD })
    await without.emulateMedia({ reducedMotion: 'reduce' })
    await without.addInitScript(() => {
      const style = new CSSStyleSheet()
      style.replaceSync('.all-places { display: none !important }')
      document.adoptedStyleSheets = [style]
    })
    for (const width of [768, 1000, 1180, 1280, 1440, 1536]) {
      for (const one of [page, without]) {
        await one.bringToFront()
        await one.setViewportSize({ width, height: 800 })
        await open(one)
      }
      const places = (all: Awaited<ReturnType<typeof signs>>) => all.map(({ label, x, y }) => `${label} ${Math.round(x)} ${Math.round(y)}`)
      expect(places(await signs(page)), `${width} px`).toEqual(places(await signs(without)))
      const over = await allPlaces(page).evaluate((one) => {
        const { left, right, top, bottom } = one.getBoundingClientRect()
        const spots = [[left + 4, top + 2], [right - 4, top + 2], [left + 4, bottom - 2], [right - 4, bottom - 2]] as const
        return spots.map(([x, y]) => document.elementFromPoint(x, y)).filter((top) => !one.contains(top)).map((top) => top?.className)
      })
      expect(over, `${width} px: what lies over the switch`).toEqual([])
    }
  })
}

test('a click on the name over the chosen sign opens no dot that lies under it', async ({ page }) => {
  await page.setViewportSize({ width: 1440, height: 900 })
  await page.emulateMedia({ reducedMotion: 'reduce' })
  // So close together that there is a dot under every name.
  await standIn(page, { places: grid(40, 40, { step: 0.004 }) })
  await open(page)
  await allPlaces(page).click()
  const name = (await page.locator(".mark[aria-pressed='true'] + .tag").boundingBox())!
  // The first sign is at the corner in the south west, so there are dots on its right. The map says so once it is pointed at.
  await expect.poll(async () => {
    await page.mouse.move(name.x + name.width + 30, name.y)
    await page.mouse.move(name.x + name.width + 31, name.y)
    return page.locator('.maplibregl-canvas').evaluate((canvas) => canvas.style.cursor)
  }).toBe('pointer')

  await page.mouse.click(name.x + name.width / 2, name.y + name.height / 2)

  await page.waitForTimeout(300)
  await expect(heading(page)).toHaveText((await page.locator(".mark[aria-pressed='true'] + .tag").textContent())!)
  await expect(allSigns(page)).toHaveCount(8)
})

test('the map follows the theme while it is open, and keeps its signs and dots where they are', async ({ page }) => {
  await page.emulateMedia({ colorScheme: 'light', reducedMotion: 'reduce' })
  await standIn(page, { places: WORLD })
  await open(page)
  await allPlaces(page).click()
  await page.mouse.move(0, 0)
  const { spot } = await quiet(page)
  const before = await signs(page)
  const ground = async () => ratio(corner(await picture(page, spot)), '#000')
  const dot = async () => {
    const now = await picture(page, spot)
    return ratio(middle(now), corner(now))
  }
  await expect.poll(dot).toBeGreaterThanOrEqual(3)
  expect(await ground()).toBeGreaterThan(14)

  await page.emulateMedia({ colorScheme: 'dark' })
  await expect.poll(ground).toBeLessThan(3)
  await expect.poll(dot).toBeGreaterThanOrEqual(3)
  expect(await signs(page)).toEqual(before)

  await page.emulateMedia({ colorScheme: 'light' })
  await expect.poll(ground).toBeGreaterThan(14)
  expect(await signs(page)).toEqual(before)
})

test('the small map of a page follows the theme too', async ({ page }) => {
  await page.emulateMedia({ colorScheme: 'dark', reducedMotion: 'reduce' })
  await standIn(page, { pages: { Q41: itemPage(41, { nearby: neighbors(2, 3), nearbyTotal: 3 }) } })
  await page.goto('/items/Q41')
  await expect(page.locator('.small-map .mark')).toHaveCount(4)
  await page.locator('.small-map').scrollIntoViewIfNeeded()
  await rest(page, '.small-map .mark')
  const box = (await page.locator('.small-map').boundingBox())!
  const ground = async () => ratio(middle(await picture(page, { x: box.x + 30, y: box.y + 30 })), '#000')

  await expect.poll(ground).toBeLessThan(3)
  await page.emulateMedia({ colorScheme: 'light' })
  await expect.poll(ground).toBeGreaterThan(14)
})

test('the switch is turned by keyboard, stays on over a reload, and is off in a new tab', async ({ page }) => {
  const { asked } = await standIn(page, { places: WORLD })
  await open(page)
  await tabTo(page, allPlaces(page))
  await page.keyboard.press('Space')
  await expect(allPlaces(page)).toBeChecked()
  await expect(allPlaces(page)).toBeFocused()

  await page.reload()
  await expect(allPlaces(page)).toBeChecked()
  await expect.poll(() => positionsAsked(asked)).toBe(2)

  const other = await page.context().newPage()
  await other.goto('/')
  await expect(allPlaces(other)).not.toBeChecked()
  expect(positionsAsked(asked)).toBe(2)
})

test('"Search this area" leaves every place with either a sign or a dot', async ({ page }) => {
  await standIn(page, { places: WORLD })
  await page.emulateMedia({ colorScheme: 'light', reducedMotion: 'reduce' })
  await open(page)
  await allPlaces(page).click()
  const first = (await signs(page)).map((one) => one.label)

  await newPlaces(page).click()
  await expect.poll(async () => (await signs(page)).map((one) => one.label)).not.toEqual(first)
  await rest(page)
  await page.mouse.move(0, 0)

  const { spot } = await quiet(page)
  await expect.poll(async () => {
    const now = await picture(page, spot)
    return ratio(middle(now), corner(now))
  }).toBeGreaterThanOrEqual(3)
})
