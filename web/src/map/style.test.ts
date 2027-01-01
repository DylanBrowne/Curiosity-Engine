import { expect, test } from 'vitest'
import type { StyleSpecification } from './create.ts'
import { mapColors, recolor, waterTextStrong } from './style.ts'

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

const made = recolor(bright, '/national-park.woff2')
const layer = (id: string) => made.layers.find((one) => one.id === id)
const paint = (id: string) => layer(id)?.paint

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
  expect(paint('label-city')).toEqual({ 'text-color': '#2a1a10', 'text-halo-color': mapColors.land, 'text-halo-width': 1.4 })
  expect(paint('water-name')).toEqual({ 'text-color': '#1f4f63', 'text-halo-color': mapColors.water, 'text-halo-width': 1.4 })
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
  const strong = recolor(bright, '/national-park.woff2', true)
  const rest = (style: StyleSpecification) => style.layers.filter((one) => one.id !== 'water-name')

  expect(strong.layers.find((one) => one.id === 'water-name')?.paint).toEqual({ 'text-color': waterTextStrong, 'text-halo-color': mapColors.water, 'text-halo-width': 1.4 })
  expect(rest(strong)).toEqual(rest(made))
})
