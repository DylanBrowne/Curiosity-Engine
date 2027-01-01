import { expect, type Page } from '@playwright/test'
import { browserFont, chosenBefore, cutOff, heading, markers, sideways, standIn, tabTo, test } from './standin.ts'

const menu = (page: Page, name: string) => page.getByRole('navigation').getByRole('link', { name, exact: true })

test('the menu leads to About, and its address does too', async ({ page }) => {
  await standIn(page)
  await page.goto('/')
  await expect(markers(page)).toHaveCount(8)

  await menu(page, 'About').click()
  await expect(page).toHaveURL(/\/about$/)
  await expect(heading(page)).toHaveText('About')
  await expect(heading(page)).toBeFocused()

  await page.reload()
  await expect(heading(page)).toHaveText('About')
  await expect(page).toHaveTitle('About, Curiosity Engine')
  await expect(page.getByText('Version 0.5.0')).toBeVisible()
})

test('by keyboard alone: to the menu entry, to the screen and to its links', async ({ page }) => {
  await standIn(page)
  await page.goto('/settings')

  await tabTo(page, menu(page, 'About'))
  await page.keyboard.press('Enter')
  await expect(heading(page)).toBeFocused()

  await tabTo(page, page.getByRole('link', { name: 'Wikidata', exact: true }))
  expect(await page.getByRole('link', { name: 'Wikidata', exact: true }).evaluate((one) => getComputedStyle(one).outlineStyle)).toBe('solid')
  await tabTo(page, page.getByRole('link', { name: 'The project on GitHub' }).last())
})

for (const size of [16, 32]) {
  test(`at 360 px with the largest text and a browser font of ${size} px nothing is sideways or covered by the menu`, async ({ page }) => {
    await page.setViewportSize({ width: 360, height: 740 })
    await chosenBefore(page, { text: 'larger' })
    await standIn(page)
    await browserFont(page, size)
    await page.goto('/about')
    await expect(heading(page)).toHaveText('About')

    expect(await sideways(page)).toBe(0)
    expect(await cutOff(page)).toEqual([])
    // All three entries of the menu are on the screen, none over another.
    const boxes = await Promise.all(['Explore', 'Settings', 'About'].map(async (name) => (await menu(page, name).boundingBox())!))
    boxes.forEach((box, at) => {
      expect(box.x).toBeGreaterThanOrEqual(0)
      expect(box.x + box.width).toBeLessThanOrEqual(360)
      if (at) expect(box.x).toBeGreaterThanOrEqual(boxes[at - 1]!.x + boxes[at - 1]!.width)
    })
  })
}

test('while the page is open nothing is asked of any other server', async ({ page }) => {
  const { asked } = await standIn(page)
  const elsewhere: string[] = []
  page.context().on('request', (request) => {
    const url = new URL(request.url())
    if (url.protocol !== 'data:' && url.hostname !== '127.0.0.1') elsewhere.push(url.href)
  })

  await page.goto('/about')
  await expect(page.getByText('Version 0.5.0')).toBeVisible()
  await page.waitForLoadState('networkidle')

  expect(elsewhere).toEqual([])
  expect(asked).toEqual([])
})

for (const width of [1440, 1920]) {
  test(`at ${width} px the lines of text are at most 40rem wide`, async ({ page }) => {
    await page.setViewportSize({ width, height: 900 })
    await standIn(page)
    await page.goto('/about')
    await expect(heading(page)).toHaveText('About')

    const widest = await page.locator('main p').evaluateAll((all) => Math.max(...all.map((one) => one.getBoundingClientRect().width)))
    expect(widest).toBeLessThanOrEqual(640)
  })
}

type Box = { left: number; right: number; top: number; bottom: number }

/** Where the parts of the page, the lines of each but the sources, and the sources begin. */
async function places(page: Page) {
  const boxes = (selector: string) =>
    page.locator(selector).evaluateAll((all) => all.map((one) => {
      const { left, right, top, bottom } = one.getBoundingClientRect()
      return { left, right, top, bottom }
    }))
  const section = (at: number) => `.about-page section:nth-of-type(${at})`
  return {
    parts: await boxes('.about-page section'),
    headings: await boxes('.about-page section > h2'),
    // What this is and your data.
    lines: await Promise.all([1, 2].map((at) => boxes(`${section(at)} > :not(h2)`))),
    // Contact and version.
    contact: await boxes(`${section(4)} > :not(h2)`),
    sources: await boxes('.about-page li'),
  }
}

/** One part after the other, none beside another. */
function below(column: Box[]) {
  column.slice(1).forEach((box, before) => {
    expect(box.left).toBe(column[before]!.left)
    expect(box.top).toBeGreaterThanOrEqual(column[before]!.bottom)
  })
}

test('at 1440 px every part goes across the page, its lines in two columns read row by row', async ({ page }) => {
  await standIn(page)
  await page.goto('/about')
  await expect(heading(page)).toHaveText('About')

  const { parts, headings, lines, contact, sources } = await places(page)
  below(parts)
  for (const part of parts) expect(part.right - part.left).toBeCloseTo(parts[2]!.right - parts[2]!.left, 0)
  for (const [at, all] of [...lines, sources].entries()) {
    const [first, second, third] = all
    // The second beside the first, the third below both, and all below the heading of the part.
    expect(second!.top, `part ${at}`).toBe(first!.top)
    expect(second!.left).toBeCloseTo(sources[1]!.left, 0)
    expect(third!.left).toBe(first!.left)
    expect(third!.top).toBeGreaterThanOrEqual(Math.max(first!.bottom, second!.bottom))
  }
  lines.forEach((all, at) => expect(all[0]!.top).toBeGreaterThanOrEqual(headings[at]!.bottom))
  // Contact and version is one block: the link right below its sentence, then the version.
  below(contact)
  expect(contact[1]!.top - contact[0]!.bottom).toBeLessThan(1)
  expect(await sideways(page)).toBe(0)
  expect(await cutOff(page)).toEqual([])
})

test('at 1024 px everything is in one column', async ({ page }) => {
  await page.setViewportSize({ width: 1024, height: 768 })
  await standIn(page)
  await page.goto('/about')
  await expect(heading(page)).toHaveText('About')

  const { parts, lines, contact, sources } = await places(page)
  for (const column of [parts, ...lines, contact, sources]) below(column)
  expect(await sideways(page)).toBe(0)
  expect(await cutOff(page)).toEqual([])
})
