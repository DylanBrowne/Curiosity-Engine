// Is every text of the app easy enough to read? Calculated from the colors themselves, so that a
// later change of one fails here.
import { expect, test } from 'vitest'
import { mapColors, mapVariables, waterTextStrong } from '../map/style.ts'
import { ratio, themes, type Theme } from './contrast.ts'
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

// The map is the same by day and by night.
const onMap = [
  ['names of streets and parts of town', mapColors.text, mapColors.land],
  ['names of cities', mapColors.cityText, mapColors.land],
  ['names on the water', mapColors.waterText, mapColors.water],
] as const

test.each(onMap)('the map: %s have at least 4.5:1', (_, text, ground) => {
  expect(ratio(text, ground)).toBeGreaterThanOrEqual(4.5)
})

test('the map: with high contrast every name has at least 7:1', () => {
  expect(ratio(mapColors.text, mapColors.land)).toBeGreaterThanOrEqual(7)
  expect(ratio(mapColors.cityText, mapColors.land)).toBeGreaterThanOrEqual(7)
  expect(ratio(waterTextStrong, mapColors.water)).toBeGreaterThanOrEqual(7)
})

test('the map: the credit has at least 7:1 over whatever lies under its ground', () => {
  const ground = mapVariables['--map-credit-ground']!
  for (const under of [mapColors.land, mapColors.water, mapColors.green, mapColors.major, mapColors.path, mapColors.ferry]) {
    expect(ratio(mapVariables['--map-focus']!, under, ground)).toBeGreaterThanOrEqual(7)
  }
})

// What can be pressed on the map is seen by its own color or by its border.
test.each(high)('%s: with high contrast a button on the map has an edge of at least 3:1', (theme) => {
  for (const ground of [mapColors.land, mapColors.water, mapColors.green]) {
    const edges = [all[theme]['--piece']!, all[theme]['--line']!].map((edge) => ratio(edge, ground))
    expect(Math.max(...edges)).toBeGreaterThanOrEqual(3)
  }
})
