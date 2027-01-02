import { expect, test } from 'vitest'
import type { StyleSpecification } from './create.ts'
import { dotColors, mapColors, mapVariables, recolor, withDots } from './style.ts'

const source = 'openmaptiles'
// A small copy of the layers of the style Bright, one for each kind that is treated on its own.
const bright: StyleSpecification = {
  version: 8,
  sprite: 'https://tiles.openfreemap.org/sprites/ofm',
  sources: {
    openmaptiles: { type: 'vector', url: 'https://tiles.openfreemap.org/planet' },
    ne2_shaded: { type: 'raster', tiles: ['https://tiles.openfreemap.org/natural_earth/{z}/{x}/{y}.png'] },
  },
  layers: [
    { id: 'background', type: 'background', paint: { 'background-color': '#f8f4f0' } },
    { id: 'natural_earth', type: 'raster', source: 'ne2_shaded' },
    { id: 'water', type: 'fill', source, 'source-layer': 'water', paint: { 'fill-color': '#000', 'fill-opacity': 0.5 } },
    { id: 'waterway-river', type: 'line', source, 'source-layer': 'waterway', paint: { 'line-color': '#000', 'line-width': 3 } },
    { id: 'park', type: 'fill', source, 'source-layer': 'park', paint: { 'fill-color': '#000' } },
    { id: 'landcover-wood', type: 'fill', source, 'source-layer': 'landcover', paint: { 'fill-color': '#000' } },
    { id: 'landcover-sand', type: 'fill', source, 'source-layer': 'landcover', paint: { 'fill-color': '#000' } },
    { id: 'landuse-residential', type: 'fill', source, 'source-layer': 'landuse', paint: { 'fill-color': '#000' } },
    { id: 'highway-primary-casing', type: 'line', source, 'source-layer': 'transportation', paint: { 'line-color': '#000', 'line-width': 6 } },
    { id: 'highway-primary', type: 'line', source, 'source-layer': 'transportation', paint: { 'line-color': '#000', 'line-width': 4 } },
    { id: 'highway-minor', type: 'line', source, 'source-layer': 'transportation', paint: { 'line-color': '#000', 'line-width': 2 } },
    { id: 'highway-path', type: 'line', source, 'source-layer': 'transportation', paint: { 'line-color': '#000', 'line-dasharray': [1, 1] } },
    { id: 'railway', type: 'line', source, 'source-layer': 'transportation', paint: { 'line-color': '#000' } },
    { id: 'highway-shield', type: 'symbol', source, 'source-layer': 'transportation_name', layout: { 'icon-image': 'road' } },
    { id: 'poi', type: 'symbol', source, 'source-layer': 'poi', layout: { 'icon-image': 'museum' } },
    { id: 'water-name', type: 'symbol', source, 'source-layer': 'water_name', layout: { 'text-field': 'x' } },
    {
      id: 'label-city',
      type: 'symbol',
      source,
      'source-layer': 'place',
      layout: { 'text-field': 'x', 'icon-image': 'dot', 'text-transform': 'uppercase', 'text-anchor': 'bottom' },
    },
    { id: 'something-new', type: 'fill', source, 'source-layer': 'unheard_of', paint: { 'fill-color': '#000' } },
  ],
}

const made = recolor(bright, '/national-park.woff2', 'light')
const layer = (id: string) => made.layers.find((one) => one.id === id)
const paint = (id: string) => layer(id)?.paint

// Dylan picked this map and wants it to stay exactly so. Each value is written out, so that the dark map
// beside it can't change one of them unseen.
test('the light map is the picked one, value by value', () => {
  expect(mapColors.light).toEqual({
    land: '#f4f5ec', water: '#9fcbdc', green: '#c3daa9', building: '#e3e2d4', minor: '#ffffff', major: '#dcb878', casing: '#d5d6c6',
    path: '#b98d5c', ferry: '#5c93a9', text: '#4a4437', cityText: '#2a1a10', waterText: '#1f4f63', waterTextStrong: '#113445',
  })
  expect(mapVariables.light).toMatchObject({
    '--map-water': '#9fcbdc', '--map-ink': '#14222b', '--map-focus': '#0a2233', '--map-credit-ground': 'rgb(244 245 236 / .92)',
    '--mark': '#16425a', '--mark-ink': '#eef2f1', '--mark-edge': '#fbf8ef', '--mark-chosen': '#f0b392',
    '--mark-shadow': 'rgb(20 39 47 / .38)', '--mark-shadow-chosen': 'rgb(20 39 47 / .4)',
  })
})

test('the dark map has the same layers with the same shapes, and other colors', () => {
  const dark = recolor(bright, '/national-park.woff2', 'dark')
  const shapes = (style: StyleSpecification) =>
    style.layers.map((one) => ({ ...one, paint: Object.entries(one.paint ?? {}).filter(([key]) => !key.endsWith('color')) }))

  expect(shapes(dark)).toEqual(shapes(made))
  expect(dark.layers.find((one) => one.id === 'background')?.paint).toEqual({ 'background-color': mapColors.dark.land })
  for (const [name, color] of Object.entries(mapColors.dark)) {
    expect([name, color]).not.toEqual([name, mapColors.light[name as keyof typeof mapColors.light]])
  }
  expect(Object.keys(mapVariables.dark)).toEqual(Object.keys(mapVariables.light))
})

test('land, water, parks and roads get the colors of the look', () => {
  expect(paint('background')).toEqual({ 'background-color': '#f4f5ec' })
  expect(paint('water')).toEqual({ 'fill-color': '#9fcbdc' })
  expect(paint('waterway-river')).toEqual({ 'line-color': '#9fcbdc', 'line-width': 3 })
  expect(paint('park')).toEqual({ 'fill-color': '#c3daa9' })
  expect(paint('landcover-wood')).toEqual({ 'fill-color': '#c3daa9' })
  expect(paint('highway-primary')).toEqual({ 'line-color': '#dcb878', 'line-width': 4 })
  expect(paint('highway-primary-casing')).toEqual({ 'line-color': '#d5d6c6', 'line-width': 6 })
  expect(paint('highway-minor')).toEqual({ 'line-color': '#ffffff', 'line-width': 2 })
  expect(paint('highway-path')).toEqual({ 'line-color': '#b98d5c', 'line-width': 1, 'line-dasharray': [1, 1] })
})

test('names are in National Park, without icons and capitals', () => {
  expect(layer('label-city')?.layout).toEqual({ 'text-field': 'x', 'text-font': ['National Park'], 'text-size': 17 })
  expect(paint('label-city')).toEqual({ 'text-color': '#2a1a10', 'text-halo-color': mapColors.light.land, 'text-halo-width': 1.4 })
  expect(paint('water-name')).toEqual({ 'text-color': '#1f4f63', 'text-halo-color': mapColors.light.water, 'text-halo-width': 1.4 })
  expect(made['font-faces']).toEqual({ 'National Park': '/national-park.woff2' })
})

test('what the look leaves out is gone, also a layer it does not know', () => {
  expect(made.layers.map((one) => one.id)).toEqual([
    'background', 'water', 'waterway-river', 'park', 'landcover-wood', 'highway-primary-casing', 'highway-primary',
    'highway-minor', 'highway-path', 'water-name', 'label-city',
  ])
})

test('only the source of the map stays', () => {
  expect(Object.keys(made.sources)).toEqual(['openmaptiles'])
})

test('no icons are loaded, since the look has none', () => {
  expect(made.sprite).toBeUndefined()
})

test('with high contrast only the names on the water are darker', () => {
  const strong = recolor(bright, '/national-park.woff2', 'light', true)
  const rest = (style: StyleSpecification) => style.layers.filter((one) => one.id !== 'water-name')

  expect(strong.layers.find((one) => one.id === 'water-name')?.paint).toEqual({ 'text-color': mapColors.light.waterTextStrong, 'text-halo-color': mapColors.light.water, 'text-halo-width': 1.4 })
  expect(rest(strong)).toEqual(rest(made))
})

test('the dots lie over everything but the names, each at its place and in the colors of the map', () => {
  const dots = [{ qid: 'Q1', lat: 47.6, lon: -122.3 }, { qid: 'Q2', lat: 48.5, lon: -123.2 }]

  for (const theme of ['light', 'dark'] as const) {
    const plain = recolor(bright, '/national-park.woff2', theme)
    const dotted = withDots(plain, dots, theme)

    const ids = dotted.layers.map((one) => one.id)
    expect(ids.slice(-3)).toEqual(['dots', 'water-name', 'label-city'])
    expect(dotted.layers.filter((one) => one.id !== 'dots')).toEqual(plain.layers)
    expect(dotted.layers.find((one) => one.id === 'dots')?.paint).toMatchObject({
      'circle-color': dotColors[theme].fill, 'circle-stroke-color': dotColors[theme].rim,
    })
    expect(dotted.sources.openmaptiles).toEqual(plain.sources.openmaptiles)
    expect(JSON.stringify(dotted.sources.dots)).toContain('[[-122.3,47.6],[-123.2,48.5]]')
  }
})
