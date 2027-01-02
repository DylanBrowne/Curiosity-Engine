import { expect, type Locator, type Page } from '@playwright/test'
import { ratio } from '../src/styles/contrast.ts'
import {
  browserFont, chosenBefore, cutOff, grid, heading, hidden, hiddenSigns, inList, itemPage, list, markers, names, neighbors,
  newPlaces, onMap, rest, sideways, standIn, tabTo, test,
} from './standin.ts'

const HERE = grid(25, 25)[312]!
/** The page of a place with 8 places around it. */
const here = () => itemPage(313, { location: HERE.location, nearby: neighbors(2, 8), nearbyTotal: 8 })
const withPage = { pages: { Q313: here() }, nearby: { Q313: neighbors(2, 8) } }

const group = (page: Page, name: string) => page.getByRole('radiogroup', { name })
const radio = (page: Page, name: string, choice: string) => group(page, name).getByRole('radio', { name: choice, exact: true })
const button = (page: Page, name: string) => page.getByRole('button', { name, exact: true })
const menu = (page: Page, name: string) => page.getByRole('navigation').getByRole('link', { name })
const dialog = (page: Page) => page.getByRole('dialog')

async function choose(page: Page, name: string, choice: string): Promise<void> {
  await radio(page, name, choice).check()
  await expect(radio(page, name, choice)).toBeChecked()
}

const style = (of: Locator, property: string, part: string | null = null) =>
  of.evaluate((element, [name, pseudo]) => getComputedStyle(element, pseudo).getPropertyValue(name!), [property, part] as const)

const size = async (of: Locator) => parseFloat(await style(of, 'font-size'))

async function open(page: Page): Promise<void> {
  await page.goto('/')
  await expect(markers(page)).toHaveCount(8)
  await rest(page)
}

/** Opens Settings, and then does it again after a reload, so that what was stored counts. */
async function settingsThenReload(page: Page, change: () => Promise<void>, holds: () => Promise<void>): Promise<void> {
  await page.goto('/settings')
  await change()
  await holds()
  await page.reload()
  await holds()
}

test('the appearance changes the colors at once, and stays', async ({ page }) => {
  await standIn(page)
  const background = () => style(page.locator('body'), 'background-color')

  await page.goto('/settings')
  expect(await background()).toBe('rgb(228, 230, 224)')
  await settingsThenReload(page, () => choose(page, 'Appearance', 'Dark'), async () => {
    await expect.poll(background).toBe('rgb(12, 37, 54)')
    await expect(radio(page, 'Appearance', 'Dark')).toBeChecked()
  })
})

test('the text size changes the words at once, and stays', async ({ page }) => {
  await standIn(page)
  await page.goto('/settings')
  const before = await size(heading(page))

  await settingsThenReload(page, () => choose(page, 'Text size', 'Larger'), async () => {
    await expect.poll(() => size(heading(page))).toBeCloseTo(before * 1.25, 1)
  })
})

test('high contrast takes the paper away and gives what can be pressed a border', async ({ page }) => {
  await standIn(page)
  const edge = () => style(button(page, 'Reset all settings'), 'border-top-width')
  await page.goto('/settings')
  expect(await edge()).toBe('0px')

  await settingsThenReload(page, () => choose(page, 'High contrast', 'On'), async () => {
    await expect.poll(edge).toBe('1px')
    expect(await style(page.locator('body'), 'opacity', '::before')).toBe('0')
  })
})

test('with high contrast everything that can be pressed has a border', async ({ page }) => {
  await chosenBefore(page, { contrast: 'on' })
  await standIn(page, withPage)
  const bordered = async (of: Locator) => {
    expect(await style(of, 'border-top-style')).toBe('solid')
    expect(parseFloat(await style(of, 'border-top-width'))).toBeGreaterThanOrEqual(1)
  }

  await open(page)
  const [, second] = await names(page)
  for (const one of [
    newPlaces(page), menu(page, 'Settings'), page.getByRole('link', { name: 'Curiosity Engine' }),
    inList(page, second!), page.locator('.zoom'), page.getByRole('link', { name: 'Open', exact: true }),
  ]) await bordered(one)

  await page.goto('/items/Q313')
  for (const one of [page.getByRole('link', { name: 'Map', exact: true }), button(page, 'Directions'), button(page, 'Show on the map')]) await bordered(one)
  await button(page, 'Directions').click()
  await bordered(button(page, 'Cancel'))

  await page.goto('/settings')
  await bordered(radio(page, 'Distances', 'Miles').locator('+ span'))
})

test('less motion makes the map jump', async ({ page }) => {
  await standIn(page)
  await page.goto('/settings')
  // A clock that the test can stop, so that the map is looked at while it would still glide.
  await page.clock.install()
  const spots = () => markers(page).evaluateAll((all) => all.map((one) => Math.round(one.getBoundingClientRect().x)))
  const zoomIn = async () => {
    await menu(page, 'Explore').click()
    await expect(markers(page)).toHaveCount(8)
    await rest(page)
    // Stopped, so that only the test lets time pass: a busy machine must not finish the glide by itself.
    await page.clock.pauseAt((await page.evaluate(() => Date.now())) + 1000)
    await button(page, 'Zoom in').click()
    await page.clock.runFor(60)
    const soon = await spots()
    await page.clock.runFor(2000)
    const end = await spots()
    await page.clock.resume()
    return { soon, end }
  }

  await choose(page, 'Less motion', 'Off')
  const glides = await zoomIn()
  expect(glides.soon).not.toEqual(glides.end)

  await menu(page, 'Settings').click()
  await choose(page, 'Less motion', 'On')
  const jumps = await zoomIn()
  expect(jumps.soon).toEqual(jumps.end)

  await page.reload()
  await menu(page, 'Settings').click()
  await expect(radio(page, 'Less motion', 'On')).toBeChecked()
  const still = await zoomIn()
  expect(still.soon).toEqual(still.end)
})

test('the app for directions is the chosen one, and can be changed back', async ({ page }) => {
  await standIn(page, withPage)
  const link = page.getByRole('link', { name: 'Directions in Waze' })
  await settingsThenReload(page, () => choose(page, 'Open directions in', 'Waze'), async () => {
    await expect(radio(page, 'Open directions in', 'Waze')).toBeChecked()
  })

  await page.goto('/items/Q313')
  await expect(link).toHaveAttribute('href', /^https:\/\/waze\.com\//)

  await menu(page, 'Settings').click()
  await choose(page, 'Open directions in', 'Ask me')
  await page.goBack()
  await expect(button(page, 'Directions')).toBeVisible()
  await expect(link).toHaveCount(0)
})

test('distances change on a page that was opened, without a new request', async ({ page }) => {
  const { asked } = await standIn(page, withPage)
  await page.goto('/items/Q313')
  const near = page.getByRole('region', { name: 'Nearby', exact: true })
  await expect(near).toContainText('0.1 mi')

  await menu(page, 'Settings').click()
  await choose(page, 'Distances', 'Kilometers')
  await page.goBack()

  await expect(near).toContainText('200 m')
  await expect(near).not.toContainText('0.1 mi')
  expect(asked).toHaveLength(1)
  await page.reload()
  await expect(near).toContainText('200 m')
})

test('by keyboard alone: one stop for each group, arrows, and the question', async ({ page }) => {
  await standIn(page)
  await page.goto('/settings')
  await expect(heading(page)).toHaveText('Settings')
  const focused = () => page.evaluate(() => {
    const now = document.activeElement
    const group = now?.closest('[role="radiogroup"]')?.getAttribute('aria-labelledby')
    const word = now instanceof HTMLInputElement ? now.parentElement?.textContent : now?.textContent
    return group ? `${document.getElementById(group)?.textContent}: ${word}` : word
  })

  const stops: (string | null | undefined)[] = []
  for (let press = 0; press < 12; press++) {
    await page.keyboard.press('Tab')
    stops.push(await focused())
  }
  expect(stops).toEqual([
    'Curiosity Engine', 'Explore', 'Settings', 'About', 'Appearance: Same as device', 'Text size: Normal', 'High contrast: Same as device',
    'Less motion: Same as device', 'Open at my location: When I ask', 'Open directions in: Ask me', 'Distances: Miles', 'Reset all settings',
  ])

  // Back to the text size, and one to the right of it.
  for (let press = 0; press < 6; press++) await page.keyboard.press('Shift+Tab')
  await page.keyboard.press('ArrowRight')
  await expect(radio(page, 'Text size', 'Large')).toBeChecked()
  await expect(radio(page, 'Text size', 'Large')).toBeFocused()
  // The ring is on the word, since the button itself is not seen.
  expect(await style(radio(page, 'Text size', 'Large').locator('+ span'), 'outline-style')).toBe('solid')

  const reset = button(page, 'Reset all settings').first()
  await tabTo(page, reset)
  await page.keyboard.press('Enter')
  await expect(dialog(page).getByRole('button', { name: 'Cancel' })).toBeFocused()
  await page.keyboard.press('Escape')
  await expect(dialog(page)).toHaveCount(0)
  await expect(reset).toBeFocused()
  await expect(radio(page, 'Text size', 'Large')).toBeChecked()

  await page.keyboard.press('Enter')
  await page.keyboard.press('Shift+Tab')
  await expect(dialog(page).getByRole('button', { name: 'Reset all settings' })).toBeFocused()
  await page.keyboard.press('Enter')
  await expect(dialog(page)).toHaveCount(0)
  await expect(reset).toBeFocused()
  await expect(radio(page, 'Text size', 'Normal')).toBeChecked()
  await expect(page.getByRole('status')).toContainText('Settings reset. The places start over.')
})

test('every choice is a target of at least 24 by 24 px', async ({ page }) => {
  await standIn(page)
  await page.setViewportSize({ width: 360, height: 640 })
  await page.goto('/settings')
  const all = page.getByRole('radio')
  await expect(all).toHaveCount(21)
  for (const one of await all.all()) {
    const box = (await one.boundingBox())!
    expect(Math.min(box.width, box.height)).toBeGreaterThanOrEqual(24)
  }
})

test('Cancel changes nothing, and a yes starts over, also with the places', async ({ page }) => {
  const { asked } = await standIn(page)
  await open(page)
  const first = await names(page)
  await menu(page, 'Settings').click()
  await choose(page, 'Distances', 'Kilometers')

  await button(page, 'Reset all settings').click()
  await dialog(page).getByRole('button', { name: 'Cancel' }).click()
  await expect(radio(page, 'Distances', 'Kilometers')).toBeChecked()
  await menu(page, 'Explore').click()
  expect(await names(page)).toEqual(first)
  expect(asked).toHaveLength(1)

  await menu(page, 'Settings').click()
  await button(page, 'Reset all settings').click()
  await dialog(page).getByRole('button', { name: 'Reset all settings' }).click()
  await expect(radio(page, 'Distances', 'Miles')).toBeChecked()
  // Back to the step whose set is gone.
  await page.goBack()
  await expect(markers(page)).toHaveCount(8)
  await expect(list(page)).toHaveCount(8)
  expect(asked).toHaveLength(2)
  // Nothing is left out any more, so the same places may come.
  expect(asked[1]).not.toContain('exclude')
  expect(await names(page)).toEqual(first)
})

for (const [what, prepare] of [
  ['the largest text of the settings', (page: Page) => chosenBefore(page, { text: 'larger' })],
  ['a browser font of 32 px', (page: Page) => browserFont(page, 32)],
] as const) {
  test(`at 360 px with ${what} nothing reaches past the side`, async ({ page }) => {
    await page.setViewportSize({ width: 360, height: 640 })
    await prepare(page)
    await standIn(page, withPage)
    const fits = async () => {
      expect(await sideways(page)).toBe(0)
      expect(await cutOff(page)).toEqual([])
    }

    await page.goto('/settings')
    await expect(page.getByRole('radio')).toHaveCount(21)
    await fits()
    await button(page, 'Reset all settings').click()
    await expect(dialog(page)).toBeVisible()
    await fits()

    await open(page)
    await fits()
    await page.goto('/items/Q313')
    await expect(page.locator('.small-map .mark')).toHaveCount(9)
    await fits()
  })
}

const LARGE = [
  ['the largest text of the settings', (page: Page) => chosenBefore(page, { text: 'larger' })],
  ['a browser font of 20 px', (page: Page) => browserFont(page, 20)],
  ['a browser font of 32 px', (page: Page) => browserFont(page, 32)],
] as const
const SIZES = [[1440, 900], [1024, 768], [390, 844], [360, 640]] as const

for (const [what, prepare] of LARGE) {
  for (const [width, height] of SIZES) {
    test(`with ${what} at ${width}x${height} no marker is under anything`, async ({ page }) => {
      await page.setViewportSize({ width, height })
      await prepare(page)
      await standIn(page, withPage)

      await open(page)
      await expect.poll(() => hidden(page)).toEqual([])

      await page.goto('/items/Q313')
      await expect.poll(() => hiddenSigns(page, 9)).toEqual([])
    })
  }
}

for (const font of [16, 32]) {
  test(`on a phone the credit lies over no zoom button, with a browser font of ${font} px`, async ({ page }) => {
    await page.setViewportSize({ width: 390, height: 844 })
    if (font !== 16) await browserFont(page, font)
    await standIn(page)
    await open(page)

    await expect.poll(async () => {
      const credit = (await page.locator('.map-credit').boundingBox())!
      const zoom = (await page.locator('.zoom').boundingBox())!
      return zoom.y - (credit.y + credit.height)
    }).toBeGreaterThanOrEqual(0)
  })
}

test('the room follows a text that grows while the map is there', async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 })
  await standIn(page)
  await open(page)

  await browserFont(page, 32)

  await expect.poll(async () => {
    await rest(page)
    return hidden(page)
  }).toEqual([])
})

test('with forced colors the chosen things and the lesser-known places are still told apart', async ({ page }) => {
  await page.emulateMedia({ forcedColors: 'active' })
  await standIn(page, withPage)
  await open(page)
  const all = await names(page)
  const background = (of: Locator, part: string | null = null) => style(of, 'background-color', part)
  const differ = async (one: Locator, other: Locator, part: string | null = null) =>
    expect(await background(one, part)).not.toBe(await background(other, part))

  // The menu, the list and the map.
  await differ(menu(page, 'Explore'), menu(page, 'Settings'))
  await differ(inList(page, all[0]!), inList(page, all[1]!))
  await differ(onMap(page, all[0]!).locator('.plate'), onMap(page, all[1]!).locator('.plate'), '::before')
  // A lesser-known place keeps its shape, which needs a line around it.
  const lesser = page.getByRole('region', { name: 'The places' }).locator('.plate.lesser').first()
  expect(await style(lesser, 'border-top-style', '::before')).toBe('solid')
  expect(await style(lesser, 'rotate', '::before')).toBe('45deg')
  // What can be pressed has an edge.
  for (const one of [newPlaces(page), page.locator('.zoom'), page.getByRole('link', { name: 'Open', exact: true })]) {
    expect(await style(one, 'border-top-style')).toBe('solid')
  }

  await page.goto('/items/Q313')
  await expect(page.locator('.small-map .mark')).toHaveCount(9)
  await differ(page.locator('.small-map .here .plate'), page.locator('.small-map .mark:not(.here) .plate').first(), '::before')

  await page.goto('/settings')
  await differ(radio(page, 'Distances', 'Miles').locator('+ span'), radio(page, 'Distances', 'Kilometers').locator('+ span'))
  expect(await style(button(page, 'Reset all settings'), 'border-top-style')).toBe('solid')
})

/** A computed color as the contrast helper reads it. */
const plain = (color: string) => color.replace(/^rgba?\(([^)]*)\)$/, (_, parts: string) => {
  const [red, green, blue, alpha = '1'] = parts.split(/[,/ ]+/)
  return `rgb(${red} ${green} ${blue} / ${alpha})`
})

/** A system color as the contrast theme of the moment has it. */
const system = (page: Page, name: string) =>
  page.evaluate((color) => {
    const probe = document.body.appendChild(document.createElement('div'))
    probe.style.color = color
    const computed = getComputedStyle(probe).color
    probe.remove()
    return computed
  }, name)

/**
 * What keeps the focus ring of a choice from being seen: how far it stands from the border, whether its
 * color shows against the page, and whether it runs into another choice or past the window.
 */
async function ringFaults(of: Locator): Promise<string[]> {
  const ring = await of.locator('+ span').evaluate((span) => {
    const style = getComputedStyle(span)
    const offset = parseFloat(style.outlineOffset)
    const width = style.outlineStyle === 'solid' ? parseFloat(style.outlineWidth) : 0
    const box = span.getBoundingClientRect()
    const reach = offset + width
    const [left, top, right, bottom] = [box.left - reach, box.top - reach, box.right + reach, box.bottom + reach]
    const touched = [...document.querySelectorAll('[role="radiogroup"] span')]
      .filter((other) => other !== span)
      .filter((other) => {
        const one = other.getBoundingClientRect()
        return left < one.right && right > one.left && top < one.bottom && bottom > one.top
      })
      .map((other) => other.textContent)
    return { offset, width, touched, cut: left < 0 || right > document.documentElement.clientWidth, color: style.outlineColor, page: getComputedStyle(document.body).backgroundColor }
  })
  const faults: string[] = []
  if (ring.width < 2) faults.push('no ring')
  if (ring.offset < 2) faults.push(`no gap to the border: offset ${ring.offset}px`)
  if (ratio(plain(ring.color), plain(ring.page)) < 3) faults.push(`${ring.color} on ${ring.page}`)
  if (ring.touched.length) faults.push(`runs into ${ring.touched.join(', ')}`)
  if (ring.cut) faults.push('cut off at the side')
  return faults
}

for (const mode of ['high contrast', 'forced colors'] as const) {
  for (const colorScheme of ['dark', 'light'] as const) {
    test(`with ${mode}, ${colorScheme}, the focus on a chosen choice stands apart from it`, async ({ page }) => {
      await page.emulateMedia({ colorScheme, forcedColors: mode === 'forced colors' ? 'active' : 'none' })
      if (mode === 'high contrast') await chosenBefore(page, { contrast: 'on' })
      await standIn(page)

      // Wide, and narrow enough that the rows wrap.
      for (const width of [1440, 360]) {
        await page.setViewportSize({ width, height: 800 })
        await page.goto('/settings')
        await tabTo(page, page.getByRole('radio', { checked: true }).first())
        for (let group = 0; group < 6; group++) {
          const focused = page.locator('input[type="radio"]:focus')
          await expect(focused).toBeChecked()
          expect(await ringFaults(focused), `group ${group} at ${width}px`).toEqual([])
          if (mode === 'forced colors') {
            expect(await style(focused.locator('+ span'), 'outline-color')).toBe(await system(page, 'CanvasText'))
          }
          await page.keyboard.press('Tab')
        }
      }
    })
  }
}

for (const colorScheme of ['dark', 'light'] as const) {
  test(`with forced colors, ${colorScheme}, the ring of a filled thing has a color of the contrast theme`, async ({ page }) => {
    await page.emulateMedia({ forcedColors: 'active', colorScheme })
    await standIn(page)
    await open(page)
    const [first] = await names(page)
    const ring = await system(page, 'CanvasText')

    // The chosen item of the menu and the chosen row of the list, which keep our hands on their colors.
    for (const one of [menu(page, 'Explore'), inList(page, first!)]) {
      await page.goto('/')
      await expect(markers(page)).toHaveCount(8)
      await tabTo(page, one)
      expect(await style(one, 'outline-style')).toBe('solid')
      expect(await style(one, 'outline-color')).toBe(ring)
    }
  })
}

test('with high contrast no paper lies over the map, so that its names keep their contrast', async ({ page }) => {
  await standIn(page)
  const paper = () => style(page.locator('.map-paper'), 'display', '::after')
  await open(page)
  expect(await paper()).toBe('block')

  await menu(page, 'Settings').click()
  await choose(page, 'High contrast', 'On')
  await menu(page, 'Explore').click()
  await expect.poll(paper).toBe('none')
})

// The map keeps its own colors with a contrast theme, so a color of that theme, which may be made for
// another ground, could hardly be seen on it.
for (const [colorScheme, ring] of [['dark', 'rgb(251, 248, 239)'], ['light', 'rgb(10, 34, 51)']] as const) {
  test(`with forced colors, ${colorScheme}, the ring of a marker keeps the map's own color`, async ({ page }) => {
    await page.emulateMedia({ forcedColors: 'active', colorScheme })
    await standIn(page)
    await open(page)

    // The chosen one, which is the first, and one that is not chosen.
    for (const marker of [markers(page).nth(0), markers(page).nth(1)]) {
      await tabTo(page, marker)
      expect(await style(marker, 'outline-style')).toBe('solid')
      // --map-focus of map/style.ts.
      expect(await style(marker, 'outline-color')).toBe(ring)
    }
    // The sign itself still takes the colors of the theme.
    expect(await style(markers(page).nth(1).locator('.plate'), 'forced-color-adjust')).toBe('auto')
  })
}

test('with forced colors the paper behind the page is not drawn', async ({ page }) => {
  await standIn(page)
  await page.goto('/about')
  const paper = () => style(page.locator('body'), 'content', '::before')
  expect(await paper()).toBe('""')

  await page.emulateMedia({ forcedColors: 'active' })

  expect(await paper()).toBe('none')
})

test('with forced colors and high contrast the chosen choice has a border of the theme', async ({ page }) => {
  await page.emulateMedia({ forcedColors: 'active', colorScheme: 'dark' })
  await chosenBefore(page, { contrast: 'on' })
  await standIn(page)
  await page.goto('/settings')

  const chosen = radio(page, 'Appearance', 'Same as device').locator('+ span')

  expect(await style(chosen, 'border-top-color')).toBe(await system(page, 'Highlight'))
})

test('with forced colors and high contrast the chosen entry of the menu has a border of the theme', async ({ page }) => {
  await page.emulateMedia({ forcedColors: 'active', colorScheme: 'dark' })
  await chosenBefore(page, { contrast: 'on' })
  await standIn(page)
  await page.goto('/about')

  expect(await style(menu(page, 'About'), 'border-top-color')).toBe(await system(page, 'Highlight'))
})

test('with forced colors and high contrast the chosen row of the list has a border of the theme', async ({ page }) => {
  await page.emulateMedia({ forcedColors: 'active', colorScheme: 'dark' })
  await chosenBefore(page, { contrast: 'on' })
  await standIn(page)
  await open(page)
  const [first] = await names(page)

  expect(await style(inList(page, first!), 'border-top-color')).toBe(await system(page, 'Highlight'))
})

// The two "Reset all settings" do not lie on each other here: the page ends below its opener, which can
// not be scrolled up to the dialog's. So the second click of the double click is moved there.
test('a second click after "Reset all settings" at 360 px does not reset, wherever it lands', async ({ page }) => {
  await page.setViewportSize({ width: 360, height: 740 })
  await chosenBefore(page, { distances: 'km' })
  await standIn(page)
  await page.goto('/settings')
  const opener = button(page, 'Reset all settings').first()

  await opener.click()
  const yes = (await dialog(page).getByRole('button', { name: 'Reset all settings' }).boundingBox())!
  await page.mouse.move(yes.x + yes.width / 2, yes.y + yes.height / 2)
  await page.mouse.down({ clickCount: 2 })
  await page.mouse.up({ clickCount: 2 })

  await expect(dialog(page)).toBeVisible()
  await expect(radio(page, 'Distances', 'Kilometers')).toBeChecked()
})
