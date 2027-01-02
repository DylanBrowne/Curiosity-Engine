// Is every screen usable by everyone? axe with the rules of WCAG 2.0 to 2.2, A and AA, a translation
// tool, the keyboard alone, a narrow and a zoomed window, and the scans of paper that the contrast of
// styles/contrast.test.ts is calculated with.
import AxeBuilder from '@axe-core/playwright'
import { expect, type Locator, type Page } from '@playwright/test'
import { PAPER, PAPER_STRENGTH } from '../src/styles/contrast.ts'
import {
  allPlaces, allSigns, chosen, cutOff, grid, heading, inList, itemPage, link, markers, names, neighbor, neighbors, rest, scriptedLocation, sideways,
  standIn, test, translate, type StandInOptions,
} from './standin.ts'

const RULES = ['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa', 'wcag22aa']

const HERE = grid(25, 25)[312]!
const source = (name: string) => ({ name, url: 'https://example.org/1', license: 'CC BY-SA 4.0', licenseUrl: 'https://creativecommons.org/licenses/by-sa/4.0/' })
const long = Array.from({ length: 30 }, (_, i) => `Sentence ${i + 1} says something.`).join(' ')

/** A page that has every part. */
const everything = () =>
  itemPage(313, {
    location: HERE.location,
    summary: { text: long, source: source('Wikipedia') },
    music: [{ kind: 'session', on: null, text: 'A record was made here.', title: 'Record', artistName: 'Player', artistQid: 'Q900', source: source('MusicBrainz') }],
    visit: {
      name: null,
      address: { houseNumber: '1', street: 'Home Street', unit: '2', city: 'Seattle', state: 'WA', postcode: '98101' },
      website: 'https://home.example.org', wheelchair: 'yes', snapshotAt: '2026-12-01T00:00:00Z', source: source('© OpenStreetMap contributors'),
    },
    nearby: neighbors(2, 8),
    nearbyTotal: 20,
    connected: [link('genre', 'out', 900, 'A topic')],
    connectedTotal: 3,
    trails: [{ steps: [link('genre', 'out', 900, 'A topic'), link('part_of', 'out', 901, 'Another')] }],
    books: [{ title: 'A book', authors: ['An author'], firstPublishYear: 1990, relation: 'about_place', source: source('Open Library') }],
  })

const nothingButAName = () =>
  itemPage(5, { kind: 'topic', description: null, hook: null, image: null, location: null, suggested: false })

const withPages: StandInOptions = {
  pages: { Q313: everything(), Q5: nothingButAName(), Q6: 'notFound' },
  nearby: { Q313: neighbors(2, 20) },
}

const text = (page: Page, words: string) => page.getByRole('main').getByText(words, { exact: true })
const button = (page: Page, name: string) => page.getByRole('button', { name, exact: true })

async function explore(page: Page): Promise<void> {
  await page.goto('/')
  await expect(markers(page)).toHaveCount(8)
  await rest(page)
}

/** Clicks a dot between the signs, as far from each of them as can be: close to one it would cover it. */
async function clickSomeDot(page: Page): Promise<void> {
  // On a low window the switch below the map was scrolled to.
  await page.evaluate(() => scrollTo({ top: 0, behavior: 'instant' }))
  const spots = await allSigns(page).evaluateAll((all) => {
    const at = all.map((one) => one.getBoundingClientRect()).map(({ x, y, width, height }) => ({ x: x + width / 2, y: y + height / 2 }))
    const between = (side: 'x' | 'y') => {
      const values = at.map((one) => one[side])
      const from = Math.min(...values)
      return Array.from({ length: 21 }, (_, step) => from + ((Math.max(...values) - from) * step) / 20)
    }
    const alone = ({ x, y }: { x: number; y: number }) => Math.min(...at.map((one) => Math.hypot(one.x - x, one.y - y)))
    return between('x')
      .flatMap((x) => between('y').map((y) => ({ x, y })))
      .filter(({ x, y }) => document.elementFromPoint(x, y)?.tagName === 'CANVAS')
      .sort((a, b) => alone(b) - alone(a))
  })
  const spot = spots[0]!
  // The map says so once the dots are there.
  await expect.poll(async () => {
    await page.mouse.move(spot.x + 1, spot.y)
    await page.mouse.move(spot.x, spot.y)
    return page.locator('.maplibregl-canvas').evaluate((one) => one.style.cursor)
  }).toBe('pointer')
  await page.mouse.click(spot.x, spot.y)
}

async function fullPage(page: Page): Promise<void> {
  await page.goto('/items/Q313')
  await expect(page.locator('.small-map .mark')).toHaveCount(9)
  await rest(page, '.small-map .mark')
}

async function settings(page: Page): Promise<void> {
  await page.goto('/settings')
  await expect(page.getByRole('radio')).toHaveCount(21)
}

type Screen = {
  name: string
  options?: StandInOptions
  /** Opens the screen and waits until it is as it stays. */
  open: (page: Page) => Promise<void>
}

const SCREENS: Screen[] = [
  { name: 'Explore with places', open: explore },
  {
    name: 'Explore while loading',
    open: async (page) => {
      // Never answered.
      await page.route('**/api/v1/suggestions?*', () => {})
      await page.goto('/')
      await expect(text(page, 'Loading places')).toBeVisible()
    },
  },
  {
    name: 'Explore with a failure',
    options: { fail: { api: [0] } },
    open: async (page) => {
      await page.goto('/')
      await expect(button(page, 'Try again')).toBeVisible()
    },
  },
  {
    name: 'Explore without places',
    options: { places: [] },
    open: async (page) => {
      await page.goto('/')
      await expect(button(page, 'Show the whole region')).toBeVisible()
    },
  },
  {
    name: 'Explore without a map',
    options: { fail: { map: true } },
    open: async (page) => {
      await page.goto('/')
      await expect(text(page, 'The map is missing. The places are in the list.')).toBeVisible()
      await names(page)
    },
  },
  {
    name: 'Explore with all places',
    open: async (page) => {
      await explore(page)
      await allPlaces(page).click()
      await expect(allPlaces(page)).toBeChecked()
      await expect(allPlaces(page)).toHaveAttribute('aria-busy', 'false')
    },
  },
  {
    name: 'Explore with the place of a dot',
    open: async (page) => {
      const all = grid(25, 25)
      await page.route(/\/api\/v1\/items\/Q\d+$/, (route) => {
        const number = Number(route.request().url().split('Q').at(-1))
        return route.fulfill({ json: itemPage(number, { location: all[number - 1]!.location }) })
      })
      await explore(page)
      await allPlaces(page).click()
      await clickSomeDot(page)
      await expect(allSigns(page)).toHaveCount(9)
      await rest(page)
    },
  },
  {
    name: 'Explore where the other places could not be loaded',
    options: { fail: { api: [1] } },
    open: async (page) => {
      await explore(page)
      await allPlaces(page).click()
      await expect(text(page, 'The other places could not be loaded')).toBeVisible()
    },
  },
  { name: 'a page with everything', open: fullPage },
  {
    name: 'a page with nothing but a name',
    open: async (page) => {
      await page.goto('/items/Q5')
      await expect(heading(page)).toHaveText('Place 5')
    },
  },
  {
    name: 'a page that was not found',
    open: async (page) => {
      await page.goto('/items/Q6')
      await expect(heading(page)).toHaveText('We have no page for this')
    },
  },
  {
    name: 'Settings with its question open',
    open: async (page) => {
      await settings(page)
      await button(page, 'Reset all settings').click()
      await expect(page.getByRole('dialog')).toBeVisible()
    },
  },
  { name: 'Settings', open: settings },
  {
    name: 'Directions with its question open',
    open: async (page) => {
      await fullPage(page)
      await button(page, 'Directions').click()
      await expect(page.getByRole('dialog')).toBeVisible()
    },
  },
  {
    name: 'About',
    open: async (page) => {
      await page.goto('/about')
      await expect(heading(page)).toHaveText('About')
    },
  },
]

/**
 * What axe finds, and what it could not decide, as one line for each rule and element. The one thing
 * left out is contrast it could not measure, as on the paper: styles/contrast.test.ts calculates that.
 */
async function findings(page: Page, way: string): Promise<string[]> {
  const { violations, incomplete } = await new AxeBuilder({ page }).withTags(RULES).analyze()
  const undecided = incomplete.filter((one) => one.id !== 'color-contrast').map((one) => ({ ...one, id: `undecided ${one.id}` }))
  return [...violations, ...undecided].flatMap((one) => one.nodes.map((node) => `${way}: ${one.id} at ${node.target.join(' ')}`))
}

const root = (page: Page) => page.locator('html')

async function colors(page: Page, colorScheme: 'light' | 'dark', contrast: 'no-preference' | 'more'): Promise<void> {
  await page.emulateMedia({ colorScheme, contrast, reducedMotion: 'reduce' })
  await expect(root(page)).toHaveAttribute('data-theme', colorScheme)
  await expect(root(page)).toHaveAttribute('data-contrast', contrast === 'more' ? 'more' : 'normal')
}

/** The largest text of the settings, as another tab would set it: the screen stays as it is. */
const largest = (page: Page) =>
  page.evaluate(() => {
    localStorage.setItem('curiosity.settings.1', '{"text":"larger"}')
    window.dispatchEvent(new StorageEvent('storage', { key: 'curiosity.settings.1' }))
  })

for (const { name, options, open } of SCREENS) {
  test(`axe finds nothing on ${name}`, async ({ page }) => {
    await standIn(page, { ...withPages, ...options })
    await page.emulateMedia({ reducedMotion: 'reduce' })
    await open(page)
    const found: string[] = []
    // A question that is open stays open, whatever is changed below.
    const questions = await page.getByRole('dialog').count()
    const look = async (way: string) => {
      await expect(page.getByRole('dialog')).toHaveCount(questions)
      found.push(...(await findings(page, way)))
    }

    for (const scheme of ['light', 'dark'] as const) {
      await colors(page, scheme, 'no-preference')
      await look(scheme)
      await colors(page, scheme, 'more')
      await look(`${scheme}, high contrast`)
    }
    await page.setViewportSize({ width: 360, height: 740 })
    await largest(page)
    await expect(root(page)).toHaveAttribute('data-text', 'larger')
    for (const scheme of ['light', 'dark'] as const) {
      await colors(page, scheme, 'no-preference')
      await look(`${scheme}, 360 px, largest text`)
    }

    expect(found).toEqual([])
  })
}

/** What can be pressed and cannot be reached: off the side, or under something else once scrolled to. */
const unreachable = (page: Page) =>
  page.evaluate(() => {
    const within = document.querySelector('dialog[open]') ?? document.body
    const out = [...within.querySelectorAll<HTMLElement>('a[href], button, input')].flatMap((one) => {
      // What lies on a map can be moved into sight, and the photo beside a link is for the mouse only.
      if (one.closest('.map-ground') || one.tabIndex < 0 || !one.getClientRects().length) return []
      one.scrollIntoView({ block: 'center', behavior: 'instant' })
      // The first line of it: the middle of a link over two lines may be beside both.
      const { left, right, top, bottom } = one.getClientRects()[0]!
      const at = document.elementFromPoint((left + right) / 2, (top + bottom) / 2)
      const own = at !== null && (one.contains(at) || (one.closest('label')?.contains(at) ?? false))
      const inside = left >= -1 && right <= document.documentElement.clientWidth + 1
      return own && inside ? [] : [one.outerHTML.slice(0, 100)]
    })
    window.scrollTo(0, 0)
    return out
  })

async function fits(page: Page): Promise<void> {
  expect(await sideways(page), 'sideways').toBe(0)
  expect(await cutOff(page), 'cut off').toEqual([])
  expect(await unreachable(page), 'cannot be reached').toEqual([])
}

// 200% zoom of a window of 1280 by 800 px is half as many CSS pixels, each of two of the screen.
for (const [what, use] of [
  ['at 360 px', { viewport: { width: 360, height: 740 } }],
  ['at 200% zoom', { viewport: { width: 640, height: 400 }, deviceScaleFactor: 2 }],
] as const) {
  test.describe(what, () => {
    test.use(use)

    for (const { name, options, open } of SCREENS) {
      test(`nothing is sideways, cut off or out of reach: ${name}`, async ({ page }) => {
        await standIn(page, { ...withPages, ...options })
        await open(page)

        await fits(page)
      })
    }
  })
}

/** The texts of the screen itself that a translation tool has replaced. */
const replaced = (page: Page) => page.getByRole('main').locator('font')
const menu = (page: Page, name: string | RegExp) => page.getByRole('navigation').getByRole('link', { name })

test('afterATranslation: Settings and About still change what they show', async ({ page }) => {
  await scriptedLocation(page)
  await standIn(page)
  await page.goto('/settings')
  await expect(page.getByRole('radio')).toHaveCount(21)
  const sentence = page.locator('.option .then')
  const waits = /This works once your browser allows it/
  const denied = /This app may not use your location/
  await translate(page)

  // A choice brings a sentence, and the browser's answer changes it.
  await page.getByRole('radio', { name: '~Always' }).check()
  await expect(sentence).toHaveText(waits)
  await translate(page)
  await expect(sentence).toHaveText(/^~/)
  await page.evaluate(() => window.whereabouts.change('denied'))
  await expect(sentence).toHaveText(denied)
  await expect(sentence).not.toContainText('~')
  // And another choice takes it away.
  await translate(page)
  await page.getByRole('radio', { name: /~Never$/ }).check()
  await expect(sentence).toHaveCount(0)
  await page.getByRole('button', { name: /~Reset all settings$/ }).click()
  await page.getByRole('dialog').getByRole('button', { name: 'Cancel' }).click()
  await expect(page.getByRole('dialog')).toHaveCount(0)

  await menu(page, /~About$/).click()
  await expect(heading(page)).toHaveText('About')
  await expect(replaced(page)).toHaveCount(0)
  await translate(page)
  await expect(heading(page)).toHaveText('~About')
  await menu(page, /~Settings$/).click()
  await expect(heading(page)).toHaveText('Settings')
  await expect(replaced(page)).toHaveCount(0)
})

/** What has the focus and does not show it. A heading that a new screen gives the focus has no ring. */
const unseen = (page: Page) =>
  page.evaluate(() => {
    const at = document.activeElement
    if (!at || at === document.body) return 'the focus is on nothing'
    if (at.matches('h1')) return null
    const ringed = at.matches('input[type="radio"]') ? at.nextElementSibling! : at
    const { outlineStyle, outlineWidth } = getComputedStyle(ringed)
    const { top, bottom } = ringed.getBoundingClientRect()
    if (outlineStyle === 'none' || parseFloat(outlineWidth) < 2) return `no ring: ${at.outerHTML.slice(0, 100)}`
    return bottom <= 0 || top >= window.innerHeight ? `out of sight: ${at.outerHTML.slice(0, 100)}` : null
  })

/** Presses Tab, or Shift and Tab, until the element has the focus. Each stop on the way shows it. */
async function reach(page: Page, target: Locator, key: 'Tab' | 'Shift+Tab' = 'Tab'): Promise<void> {
  for (let press = 0; press < 80; press++) {
    await page.keyboard.press(key)
    expect(await unseen(page)).toBeNull()
    if (await target.evaluate((element) => element === document.activeElement)) return
  }
  await expect(target).toBeFocused()
}

test('by keyboard alone, from the opening of the app to Settings and back', async ({ page }) => {
  const near = [neighbor(3), neighbor(4)]
  await standIn(page, {
    places: grid(2, 4),
    pages: { Q2: itemPage(2, { nearby: near, nearbyTotal: 2 }), Q3: itemPage(3, { nearby: [neighbor(2)], nearbyTotal: 1 }) },
  })
  await explore(page)
  const focusKept = async (title: Locator, words: string) => {
    await expect(title).toHaveText(words)
    expect(await unseen(page)).toBeNull()
  }

  await reach(page, inList(page, 'Place 2'))
  await page.keyboard.press('Enter')
  await focusKept(chosen(page).getByRole('heading', { level: 1 }), 'Place 2')

  await reach(page, page.getByRole('link', { name: 'Open', exact: true }), 'Shift+Tab')
  await page.keyboard.press('Enter')
  await expect(heading(page)).toHaveText('Place 2')
  await expect(heading(page)).toBeFocused()

  await reach(page, page.getByRole('main').getByRole('list').getByRole('link', { name: 'Place 3', exact: true }))
  await page.keyboard.press('Enter')
  await expect(heading(page)).toHaveText('Place 3')
  await expect(heading(page)).toBeFocused()

  await reach(page, button(page, 'Show on the map'))
  await page.keyboard.press('Enter')
  await focusKept(chosen(page).getByRole('heading', { level: 1 }), 'Place 3')
  await expect(heading(page)).toBeFocused()

  await reach(page, menu(page, 'Settings'), 'Shift+Tab')
  await page.keyboard.press('Enter')
  await expect(heading(page)).toHaveText('Settings')
  await expect(heading(page)).toBeFocused()

  await reach(page, page.getByRole('radiogroup', { name: 'Distances' }).getByRole('radio', { checked: true }))
  await page.keyboard.press('ArrowRight')
  await expect(page.getByRole('radio', { name: 'Kilometers' })).toBeChecked()
  expect(await unseen(page)).toBeNull()

  await reach(page, menu(page, 'Explore'), 'Shift+Tab')
  await page.keyboard.press('Enter')
  await focusKept(chosen(page).getByRole('heading', { level: 1 }), 'Place 3')
})

/** The darkest and the lightest point of the picture that lies over an element. */
const scan = (of: Locator, part: string) =>
  of.evaluate(async (element, pseudo) => {
    const picture = new Image()
    picture.src = /url\("([^"]+)"\)/.exec(getComputedStyle(element, pseudo).backgroundImage)![1]!
    await picture.decode()
    const canvas = new OffscreenCanvas(picture.width, picture.height)
    const context = canvas.getContext('2d')!
    context.drawImage(picture, 0, 0)
    const { data } = context.getImageData(0, 0, picture.width, picture.height)
    let darkest = 255
    let lightest = 0
    for (let at = 0; at < data.length; at += 4) {
      for (const value of data.subarray(at, at + 3)) {
        darkest = Math.min(darkest, value)
        lightest = Math.max(lightest, value)
      }
    }
    return [darkest, lightest]
  }, part)

/** The border of each sign: how wide, and whether it has the color of the lines. */
const borders = (signs: Locator) =>
  signs.evaluateAll((all) =>
    all.map((sign) => {
      const { borderTopWidth, borderTopStyle, borderTopColor } = getComputedStyle(sign, '::before')
      const probe = document.body.appendChild(document.createElement('i'))
      probe.style.color = 'var(--line)'
      const line = getComputedStyle(probe).color
      probe.remove()
      if (borderTopStyle === 'none') return 'none'
      return `${borderTopWidth} ${borderTopColor === line ? 'line' : borderTopColor}`
    }),
  )

/** The sizes of the signs, as the layout has them. */
const sizes = (signs: Locator) =>
  signs.evaluateAll((all) => all.map((one) => `${(one as HTMLElement).offsetWidth}x${(one as HTMLElement).offsetHeight}`))

for (const colorScheme of ['dark', 'light'] as const) {
  test(`with high contrast, ${colorScheme}, each sign of a list has a border, and no sign on a map`, async ({ page }) => {
    await page.emulateMedia({ colorScheme })
    // One place nearby without a hook, which has the other shape.
    const nearby = [neighbor(2, { hook: null }), ...neighbors(3, 7)]
    await standIn(page, { pages: { Q313: { ...everything(), nearby } } })
    const inLists = page.locator('.legend .plate, .near .plate')
    const onMaps = page.locator('.mark .plate')

    for (const open of [explore, fullPage]) {
      await open(page)
      expect(new Set(await borders(inLists))).toEqual(new Set(['none']))
      const before = await sizes(inLists)
      await colors(page, colorScheme, 'more')

      // Both shapes are among them.
      await expect(page.locator('.plate.lesser').first()).toBeAttached()
      expect(new Set(await borders(inLists))).toEqual(new Set(['2px line']))
      expect(await sizes(inLists)).toEqual(before)
      expect(new Set(await borders(onMaps))).toEqual(new Set(['none']))
      await page.emulateMedia({ colorScheme, contrast: 'no-preference' })
    }
  })
}

test('the scans of paper are as light and as dark as the calculation of the contrast takes them', async ({ page }) => {
  await standIn(page)
  await explore(page)

  expect(await scan(page.locator('body'), '::before')).toEqual(PAPER.calm)
  expect(await scan(page.locator('.map-paper'), '::after')).toEqual(PAPER.map)
})

/** How a scan is laid over an element: blended how, and how strongly it shows. */
const laid = (of: Locator, part: string | null = null) =>
  of.evaluate((element, pseudo) => {
    const style = getComputedStyle(element, pseudo)
    const blend = pseudo === '::after' ? style.mixBlendMode : style.backgroundBlendMode.split(', ')[0]
    return { blend, strength: Number(style.opacity), rough: Number(style.getPropertyValue(pseudo === '::after' ? '--map-rough' : '--rough')) }
  }, part)

test('the paper is laid on as strongly as the calculation of the contrast takes it', async ({ page }) => {
  await standIn(page)
  await explore(page)

  for (const colorScheme of ['dark', 'light'] as const) {
    await colors(page, colorScheme, 'no-preference')
    const behind = await laid(page.locator('body'), '::before')
    expect(behind.blend).toBe('hard-light')
    expect(behind.strength).toBe(behind.rough)
    for (const piece of [page.locator('.mapped .controls .button').first(), page.locator('.zoom')]) {
      expect(await laid(piece)).toMatchObject({ blend: 'hard-light', strength: PAPER_STRENGTH.buttons })
    }
    const over = await laid(page.locator('.map-paper'), '::after')
    expect(over).toMatchObject({ blend: 'hard-light', strength: colorScheme === 'dark' ? 0.3 : 0.5 })
    expect(over.strength).toBe(over.rough)
  }
})
