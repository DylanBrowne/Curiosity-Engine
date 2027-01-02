// Is every text of the app easy enough to read? Calculated from the colors themselves, so that a
// later change of one fails here.
import { expect, test } from 'vitest'
import { DOT_SIZES, dotColors, mapColors, mapVariables } from '../map/style.ts'
import { onPaper, PAPER, PAPER_STRENGTH, ratio, themes, type Theme } from './contrast.ts'
import css from './tokens.css?raw'

const all = themes(css)
const usual: Theme[] = ['dark', 'light']
const high: Theme[] = ['darkHigh', 'lightHigh']

// What text stands on. The later color lies on the earlier ones.
const GROUNDS = {
  page: ['--page'],
  piece: ['--piece'],
  pieceHover: ['--piece-hover'],
  pressed: ['--page', '--pressed'],
  glow: ['--glow'],
  glowHover: ['--glow-hover'],
  plate: ['--plate'],
  plateChosen: ['--plate-chosen'],
} as const

// Each text of the app, with what it stands on. The dialogs are on --page, the tag of a marker on --piece.
const TEXTS: [string, keyof typeof GROUNDS][] = [
  ['--ink', 'page'],
  ['--ink', 'piece'],
  ['--ink', 'pieceHover'],
  ['--ink', 'pressed'],
  ['--quiet', 'page'],
  ['--quiet', 'piece'],
  ['--quiet', 'pieceHover'],
  ['--quiet', 'pressed'],
  ['--chosen', 'pressed'],
  ['--on-glow', 'glow'],
  ['--on-glow', 'glowHover'],
  ['--plate-ink', 'plate'],
  ['--on-plate-chosen', 'plateChosen'],
]

const measured = (theme: Theme) => {
  const color = (name: string) => {
    const value = all[theme][name]
    if (!value) throw new Error(`${theme} has no ${name}`)
    return value
  }
  return TEXTS.map(([text, ground]) => ({
    text: `${text} on ${ground}`,
    ratio: ratio(color(text), ...GROUNDS[ground].map(color)),
  }))
}

const below = (theme: Theme, least: number) => measured(theme).filter((one) => one.ratio < least)

test('the helper knows the two ends of the scale and a color that lets the one below through', () => {
  expect(ratio('#000000', '#ffffff')).toBeCloseTo(21, 5)
  expect(ratio('#777777', '#ffffff')).toBeCloseTo(4.48, 2)
  expect(ratio('#000000', '#000000', 'rgb(255 255 255 / .5)')).toBeCloseTo(ratio('#000000', '#808080'), 1)
})

test.each(usual)('%s: all text has at least 4.5:1', (theme) => {
  expect(below(theme, 4.5)).toEqual([])
})

test.each(high)('%s: with high contrast all text has at least 7:1', (theme) => {
  expect(below(theme, 7)).toEqual([])
})

// Lines, borders of what can be pressed, and the focus ring.
test.each(high)('%s: with high contrast lines have at least 3:1 against what is around them', (theme) => {
  const of = (name: string) => all[theme][name]!
  const grounds = [[of('--page')], [of('--piece')], [of('--piece-hover')], [of('--page'), of('--pressed')]]
  for (const ground of grounds) {
    expect(ratio(of('--line'), ...ground)).toBeGreaterThanOrEqual(3)
    expect(ratio(of('--fold'), ...ground)).toBeGreaterThanOrEqual(3)
  }
})

test.each(high)('%s: high contrast keeps the color of the page and shows no paper', (theme) => {
  const usualTheme = theme === 'darkHigh' ? 'dark' : 'light'
  expect(all[theme]['--page']).toBe(all[usualTheme]['--page'])
  expect(all[theme]['--rough']).toBe('0')
})

// There are two maps, and what holds for one holds for the other.
const maps = ['light', 'dark'] as const

test.each(maps)('the %s map: names have at least 4.5:1, and with high contrast 7:1', (which) => {
  const { text, cityText, waterText, waterTextStrong, land, water } = mapColors[which]
  expect(ratio(waterText, water)).toBeGreaterThanOrEqual(4.5)
  expect(ratio(text, land)).toBeGreaterThanOrEqual(7)
  expect(ratio(cityText, land)).toBeGreaterThanOrEqual(7)
  expect(ratio(waterTextStrong, water)).toBeGreaterThanOrEqual(7)
})

test.each(maps)('the %s map: the credit has at least 7:1 over whatever lies under its ground', (which) => {
  const { land, water, green, major, path, ferry } = mapColors[which]
  const ground = mapVariables[which]['--map-credit-ground']!
  for (const under of [land, water, green, major, path, ferry]) {
    expect(ratio(mapVariables[which]['--map-focus']!, under, ground)).toBeGreaterThanOrEqual(7)
  }
})

// What can be pressed on the map is seen by its own color or by its border.
test.each(high)('%s: with high contrast a button on the map has an edge of at least 3:1', (theme) => {
  const { land, water, green } = mapColors[theme === 'darkHigh' ? 'dark' : 'light']
  for (const ground of [land, water, green]) {
    const edges = [all[theme]['--piece']!, all[theme]['--line']!].map((edge) => ratio(edge, ground))
    expect(Math.max(...edges)).toBeGreaterThanOrEqual(3)
  }
})

// The paper. Behind the page it shows as strongly as --rough says, on the buttons fully, and over the
// canvas of the map as --map-rough says. Each color is held against the darkest and the lightest point of the scan.
// With high contrast no paper is drawn: the text is held by the tests further up, and the marks below.

/** What a ground is made of with the paper on it, at one point of the scan. */
function papered(theme: Theme, ground: keyof typeof GROUNDS, grey: number): [string, ...string[]] {
  const color = (name: string) => all[theme][name]!
  const page = () => onPaper(color('--page'), grey, Number(color('--rough')))
  if (ground === 'page') return [page()]
  if (ground === 'pressed') return [page(), color('--pressed')]
  // The signs lie on the paper and have none of their own.
  if (ground === 'plate' || ground === 'plateChosen') return [color(GROUNDS[ground][0])]
  return [onPaper(color(GROUNDS[ground][0]), grey, PAPER_STRENGTH.buttons)]
}

/** The lower contrast of the two ends of the scan. */
const onBoth = (theme: Theme, color: string, ground: keyof typeof GROUNDS) =>
  Math.min(...PAPER.calm.map((grey) => ratio(all[theme][color]!, ...papered(theme, ground, grey))))

test.each(usual)('%s: all text has at least 4.5:1 on the darkest and the lightest of the paper', (theme) => {
  const low = TEXTS.filter(([text, ground]) => onBoth(theme, text, ground) < 4.5)
  expect(low).toEqual([])
})

// What is seen by its color alone: the focus ring and the signs of the list. The signs differ by theme,
// and those that are too faint are in the last test of this file.
const MARKS: Record<'dark' | 'light', [string, keyof typeof GROUNDS][]> = {
  dark: [['--glow', 'page'], ['--glow', 'piece'], ['--glow', 'pressed'], ['--plate-chosen', 'page'], ['--plate-chosen', 'pressed']],
  light: [['--glow', 'page'], ['--glow', 'piece'], ['--glow', 'pressed'], ['--plate', 'page']],
}

test.each(['dark', 'light'] as const)('%s: the focus ring and the signs have at least 3:1 on the paper', (theme) => {
  expect(MARKS[theme].filter(([mark, ground]) => onBoth(theme, mark, ground) < 3)).toEqual([])
})

// With high contrast there is no paper, and a mark is told by a border or a ring: the sign of a list
// by a border in its shape (Plate.css), what is pressed in or chosen by the border of the menu
// (Frame.css), of a choice (Choice.css) and of a row of the list (PlaceList.css).
const HIGH_MARKS: [string, string][] = [
  ['--glow', 'the focus ring'],
  ['--line', 'the border of a sign'],
  ['--ink', 'the border of the chosen entry of the menu and of a chosen choice'],
  ['--chosen', 'the border of the chosen row of the list'],
]

test.each(high)('%s: with high contrast every ring and border that marks something has at least 3:1', (theme) => {
  const of = (name: string) => all[theme][name]!
  const grounds = [[of('--page')], [of('--piece')], [of('--page'), of('--pressed')]]
  const low = HIGH_MARKS.flatMap(([mark, what]) => grounds.filter((ground) => ratio(of(mark), ...ground) < 3).map(() => what))
  expect(low).toEqual([])
})

// The numbers in the signs on a map, which no paper lies over.
test.each([...usual, ...high])('%s: the number of a sign on the map has the contrast of text', (theme) => {
  const least = theme === 'dark' || theme === 'light' ? 4.5 : 7
  const signs = mapVariables[theme === 'dark' || theme === 'darkHigh' ? 'dark' : 'light']
  expect(ratio(signs['--mark-ink']!, signs['--mark']!)).toBeGreaterThanOrEqual(least)
  expect(ratio(all[theme]['--on-plate-chosen']!, signs['--mark-chosen']!)).toBeGreaterThanOrEqual(least)
})

/** A color of a map against its ground, both under the paper that lies over the canvas. */
const underPaper = (which: (typeof maps)[number], color: string, ground: string) => {
  const rough = Number(all[which]['--map-rough'])
  return Math.min(...PAPER.map.map((grey) => ratio(onPaper(color, grey, rough), onPaper(ground, grey, rough))))
}

test.each(maps)('the %s map: under its paper the names on land have at least 4.5:1', (which) => {
  const { text, cityText, land } = mapColors[which]
  expect(underPaper(which, text, land)).toBeGreaterThanOrEqual(4.5)
  expect(underPaper(which, cityText, land)).toBeGreaterThanOrEqual(4.5)
})

test('the dark map: under its paper the names on the water have it too', () => {
  expect(underPaper('dark', mapColors.dark.waterText, mapColors.dark.water)).toBeGreaterThanOrEqual(4.5)
})

test.each(maps)('the %s map: its signs and rings have at least 3:1 on land, water and green', (which) => {
  const { land, water, green } = mapColors[which]
  const of = (name: string) => mapVariables[which][name as '--mark']!
  for (const ground of [land, water, green]) {
    // The ring of the canvas lies under the paper.
    expect(underPaper(which, of('--map-focus'), ground)).toBeGreaterThanOrEqual(3)
    // Markers and buttons lie over it.
    expect(ratio(of('--map-focus'), ground)).toBeGreaterThanOrEqual(3)
    expect(ratio(of('--mark'), ground)).toBeGreaterThanOrEqual(3)
    // The chosen sign is told by its dark rim on the light map, and by its own color on the dark one.
    expect(Math.max(ratio(of('--map-ink'), ground), ratio(of('--mark-chosen'), ground))).toBeGreaterThanOrEqual(3)
    // A button on the map has a dark and a light line around it.
    expect(Math.max(ratio(all.dark['--ring-dark']!, ground), ratio(all.dark['--ring-light']!, ground))).toBeGreaterThanOrEqual(3)
  }
})

// Dylan's condition for the dots: clearly visible on both maps, and smaller than the signs.
test.each(maps)('the %s map: a dot has at least 3:1 on all that fills an area, and on small streets', (which) => {
  const { land, water, green, building, minor } = mapColors[which]
  for (const ground of [land, water, green, building, minor]) {
    expect(underPaper(which, dotColors[which].fill, ground)).toBeGreaterThanOrEqual(3)
    expect(ratio(dotColors[which].fill, ground)).toBeGreaterThanOrEqual(3)
  }
})

// A main road, a path and a ferry line are thin, and some are about as light as the dot.
test.each(maps)('the %s map: where a dot lies on a line it is told by its rim, with at least 3:1', (which) => {
  expect(underPaper(which, dotColors[which].rim, dotColors[which].fill)).toBeGreaterThanOrEqual(3)
})

test('a dot with its rim is less than half as wide as a sign, at every zoom', () => {
  // The sign of map.css, 1.5625rem, with an edge of 2px at each side.
  const sign = 1.5625 * 16 + 2 * 2
  // Between two of these it grows evenly, and before the first and after the last it stays.
  for (const { radius, rim } of DOT_SIZES) expect(2 * (radius + rim)).toBeLessThan(sign / 2)
  expect(DOT_SIZES.length).toBeGreaterThan(1)
})

// Too faint by calculation, in the normal look. These are colors of the picked look, so they stay until
// that is decided. With high contrast each is repaired: see the tests above, and for the names on the
// water waterTextStrong. The numbers are here so that none gets fainter unseen. When one is repaired
// in the normal look, it moves to the tests above.
test('known to be too faint', () => {
  const pressed = (theme: Theme) =>
    Math.min(...PAPER.calm.map((grey) => ratio(papered(theme, 'page', grey)[0], ...papered(theme, 'pressed', grey))))
  const found = {
    'names on the water, under the paper of the light map (4.5)': underPaper('light', mapColors.light.waterText, mapColors.light.water),
    'dark: the sign of the list on the page (3)': onBoth('dark', '--plate', 'page'),
    'light: the chosen sign of the list on the page (3)': onBoth('light', '--plate-chosen', 'page'),
    'light: the chosen sign of the list on its pressed row (3)': onBoth('light', '--plate-chosen', 'pressed'),
    'dark: what is pressed in, against the page (3)': pressed('dark'),
    'light: what is pressed in, against the page (3)': pressed('light'),
  }

  expect(Object.fromEntries(Object.entries(found).map(([what, value]) => [what, Number(value.toFixed(2))]))).toEqual({
    'names on the water, under the paper of the light map (4.5)': 3.62,
    'dark: the sign of the list on the page (3)': 1.54,
    'light: the chosen sign of the list on the page (3)': 1.23,
    'light: the chosen sign of the list on its pressed row (3)': 1.02,
    'dark: what is pressed in, against the page (3)': 1.08,
    'light: what is pressed in, against the page (3)': 1.2,
  })
})
