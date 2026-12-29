// The look of the map: the shapes of the style Bright in our own colors, the same by day and by night.
// All colors of the map are here and nowhere else.
import type { CSSProperties } from 'react'
import type { LayerSpecification, StyleSpecification } from './create.ts'

export const mapColors = {
  land: '#f4f5ec',
  water: '#9fcbdc',
  green: '#c3daa9',
  building: '#e3e2d4',
  minor: '#ffffff',
  major: '#dcb878',
  casing: '#d5d6c6',
  path: '#b98d5c',
  ferry: '#5c93a9',
  text: '#4a4437',
  cityText: '#2a1a10',
  waterText: '#1f4f63',
}

/** With high contrast the names on the water are this dark. Everything else on the map stays. */
export const waterTextStrong = '#113445'

/** What lies on the map, for its style sheet. */
export const mapVariables: CSSProperties & Record<`--${string}`, string> = {
  '--map-water': mapColors.water,
  '--map-ink': '#14222b',
  '--map-focus': '#0a2233',
  '--map-credit-ground': 'rgb(244 245 236 / .92)',
  '--mark': '#16425a',
  '--mark-edge': '#fbf8ef',
  '--mark-chosen': '#f0b392',
  '--mark-shadow': 'rgb(20 39 47 / .38)',
  '--mark-shadow-chosen': 'rgb(20 39 47 / .4)',
}

const FONT = 'National Park'
const TEXT_SIZE = 13
const CITY_SIZE = 17
// What Bright sets on its names that the look does not want.
const DROPPED = ['icon-image', 'text-transform', 'text-letter-spacing', 'icon-size', 'icon-allow-overlap', 'icon-optional', 'text-offset', 'text-anchor']

type Fill = Extract<LayerSpecification, { type: 'fill' }>
type Line = Extract<LayerSpecification, { type: 'line' }>
type Name = Extract<LayerSpecification, { type: 'symbol' }>

const fill = (layer: LayerSpecification, color: string): Fill | null =>
  layer.type === 'fill' ? { ...layer, layout: {}, paint: { 'fill-color': color } } : null

function line(layer: LayerSpecification, color: string, width?: number): Line | null {
  if (layer.type !== 'line') return null
  const own = layer.paint ?? {}
  const paint: NonNullable<Line['paint']> = { 'line-color': color, 'line-width': width ?? own['line-width'] ?? 1 }
  if (own['line-dasharray'] && !width) paint['line-dasharray'] = own['line-dasharray']
  if (own['line-gap-width']) paint['line-gap-width'] = own['line-gap-width']
  return { ...layer, paint }
}

function name(layer: Name, color: string, halo: string, size: number): Name {
  const layout: NonNullable<Name['layout']> = Object.fromEntries(
    Object.entries(layer.layout ?? {}).filter(([key]) => !DROPPED.includes(key)),
  )
  layout['text-font'] = [FONT]
  layout['text-size'] = size
  return { ...layer, layout, paint: { 'text-color': color, 'text-halo-color': halo, 'text-halo-width': 1.4 } }
}

/** The layer in the look, or null if the look leaves it out. Road names, shields and places of business all go. */
function inLook(layer: LayerSpecification, strong: boolean): LayerSpecification | null {
  const { id, type } = layer
  if (type === 'background') return { ...layer, paint: { 'background-color': mapColors.land } }
  if (type === 'raster') return null
  const source = 'source-layer' in layer ? (layer['source-layer'] ?? '') : ''
  if (type === 'symbol') {
    if (/water/.test(source)) return name(layer, strong ? waterTextStrong : mapColors.waterText, mapColors.water, TEXT_SIZE)
    if (source !== 'place') return null
    return /city|town/.test(id)
      ? name(layer, mapColors.cityText, mapColors.land, CITY_SIZE)
      : name(layer, mapColors.text, mapColors.land, TEXT_SIZE)
  }
  if (source === 'water') return fill(layer, mapColors.water)
  if (source === 'waterway') return line(layer, mapColors.water)
  if (source === 'park' || id === 'landuse_park') return fill(layer, mapColors.green)
  if (source === 'landcover') return /wood|grass/.test(id) ? fill(layer, mapColors.green) : null
  if (source === 'building') return fill(layer, mapColors.building)
  if (source === 'aeroway') return line(layer, mapColors.minor, 1)
  if (source !== 'transportation' || /hatching|dashline|transit|cablecar|subtle/.test(id)) return null
  if (type === 'fill') return fill(layer, mapColors.land)
  if (/ferry/.test(id)) return line(layer, mapColors.ferry)
  if (/pier/.test(id)) return line(layer, mapColors.land)
  if (/casing/.test(id)) return line(layer, mapColors.casing)
  if (/rail/.test(id)) return null
  if (/motorway|trunk|primary|major/.test(id)) return line(layer, mapColors.major)
  if (/path|track/.test(id)) return line(layer, mapColors.path)
  return line(layer, mapColors.minor)
}

/** `font` is the address of National Park, which the names are written in. `strong` is high contrast. */
export function recolor(style: StyleSpecification, font: string, strong = false): StyleSpecification {
  const { openmaptiles } = style.sources
  if (!openmaptiles) throw new Error('The style has no map data')
  const made: StyleSpecification = {
    ...style,
    layers: style.layers.map((layer) => inLook(layer, strong)).filter((layer) => layer !== null),
    sources: { openmaptiles },
    'font-faces': { [FONT]: font },
  }
  // The icons of the style, which the look never shows.
  delete made.sprite
  return made
}
