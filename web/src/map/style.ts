// The look of the two maps: the shapes of the style Bright in our own colors, one for the light theme and one
// for the dark. All colors of a map are here and nowhere else.
import type { CSSProperties } from 'react'
import type { Point } from '../geo.ts'
import type { ExpressionSpecification, LayerSpecification, StyleSpecification } from './create.ts'

export type MapTheme = 'light' | 'dark'

type Colors = Record<
  | 'land' | 'water' | 'green' | 'building' | 'minor' | 'major' | 'casing' | 'path' | 'ferry' | 'text' | 'cityText' | 'waterText'
  // The names on the water with high contrast, where everything else on the map stays.
  | 'waterTextStrong',
  string
>

export const mapColors: Record<MapTheme, Colors> = {
  light: {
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
    waterTextStrong: '#113445',
  },
  // Land and water in the navy of the page, and the land lighter than the water, as on the sheets of the shore.
  dark: {
    land: '#1f4152',
    water: '#071c29',
    green: '#2f5b41',
    building: '#325868',
    minor: '#436c7c',
    major: '#94734a',
    casing: '#142d38',
    path: '#7d6a50',
    ferry: '#41697b',
    text: '#c9d3d2',
    cityText: '#f1ece0',
    waterText: '#8fb9ca',
    // Strong enough as it is.
    waterTextStrong: '#8fb9ca',
  },
}

/** The quiet dots. The rim sets one apart from a line it lies on, and from the next dot. */
export const dotColors: Record<MapTheme, { fill: string; rim: string }> = {
  light: { fill: '#16425a', rim: '#fbf8ef' },
  dark: { fill: '#b9d0d6', rim: '#0b1f2b' },
}

/** How large a dot is at a zoom, in px. Between two of these it grows evenly. */
export const DOT_SIZES = [
  { zoom: 7, radius: 2.75, rim: 1 },
  { zoom: 10.5, radius: 3.5, rim: 1.25 },
  { zoom: 14, radius: 5, rim: 1.75 },
]

/** What lies on each map, for its style sheet. */
export const mapVariables: Record<MapTheme, CSSProperties & Record<`--${string}`, string>> = {
  light: {
    '--map-water': mapColors.light.water,
    '--map-ink': '#14222b',
    '--map-focus': '#0a2233',
    '--map-credit-ground': 'rgb(244 245 236 / .92)',
    '--mark': '#16425a',
    '--mark-ink': '#eef2f1',
    '--mark-edge': '#fbf8ef',
    '--mark-chosen': '#f0b392',
    '--mark-shadow': 'rgb(20 39 47 / .38)',
    '--mark-shadow-chosen': 'rgb(20 39 47 / .4)',
  },
  // The signs are light here: in the navy of the light map they would sink into the land.
  dark: {
    '--map-water': mapColors.dark.water,
    '--map-ink': '#14222b',
    '--map-focus': '#fbf8ef',
    '--map-credit-ground': 'rgb(14 40 56 / .92)',
    '--mark': '#fbf8ef',
    '--mark-ink': '#14222b',
    '--mark-edge': '#0b1f2b',
    '--mark-chosen': '#f0b392',
    '--mark-shadow': 'rgb(2 10 16 / .55)',
    '--mark-shadow-chosen': 'rgb(2 10 16 / .55)',
  },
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
function inLook(layer: LayerSpecification, colors: Colors, strong: boolean): LayerSpecification | null {
  const { id, type } = layer
  if (type === 'background') return { ...layer, paint: { 'background-color': colors.land } }
  if (type === 'raster') return null
  const source = 'source-layer' in layer ? (layer['source-layer'] ?? '') : ''
  if (type === 'symbol') {
    if (/water/.test(source)) return name(layer, strong ? colors.waterTextStrong : colors.waterText, colors.water, TEXT_SIZE)
    if (source !== 'place') return null
    return /city|town/.test(id)
      ? name(layer, colors.cityText, colors.land, CITY_SIZE)
      : name(layer, colors.text, colors.land, TEXT_SIZE)
  }
  if (source === 'water') return fill(layer, colors.water)
  if (source === 'waterway') return line(layer, colors.water)
  if (source === 'park' || id === 'landuse_park') return fill(layer, colors.green)
  if (source === 'landcover') return /wood|grass/.test(id) ? fill(layer, colors.green) : null
  if (source === 'building') return fill(layer, colors.building)
  if (source === 'aeroway') return line(layer, colors.minor, 1)
  if (source !== 'transportation' || /hatching|dashline|transit|cablecar|subtle/.test(id)) return null
  if (type === 'fill') return fill(layer, colors.land)
  if (/ferry/.test(id)) return line(layer, colors.ferry)
  if (/pier/.test(id)) return line(layer, colors.land)
  if (/casing/.test(id)) return line(layer, colors.casing)
  if (/rail/.test(id)) return null
  if (/motorway|trunk|primary|major/.test(id)) return line(layer, colors.major)
  if (/path|track/.test(id)) return line(layer, colors.path)
  return line(layer, colors.minor)
}

/** `font` is the address of National Park, which the names are written in. `strong` is high contrast. */
export function recolor(style: StyleSpecification, font: string, theme: MapTheme, strong = false): StyleSpecification {
  const { openmaptiles } = style.sources
  if (!openmaptiles) throw new Error('The style has no map data')
  const made: StyleSpecification = {
    ...style,
    layers: style.layers.map((layer) => inLook(layer, mapColors[theme], strong)).filter((layer) => layer !== null),
    sources: { openmaptiles },
    'font-faces': { [FONT]: font },
  }
  // The icons of the style, which the look never shows.
  delete made.sprite
  return made
}

export type Dot = Point & { qid: string }

/** The name of their data in the style. */
export const DOTS = 'dots'

/** A style of `recolor` with the quiet dots, which lie over everything but the names. */
export function withDots(style: StyleSpecification, dots: readonly Dot[], theme: MapTheme): StyleSpecification {
  const grows = (size: 'radius' | 'rim'): ExpressionSpecification =>
    ['interpolate', ['linear'], ['zoom'], ...DOT_SIZES.flatMap((one) => [one.zoom, one[size]])]
  const names = style.layers.findIndex((layer) => layer.type === 'symbol')
  const at = names < 0 ? style.layers.length : names
  const layer: LayerSpecification = {
    id: DOTS,
    type: 'circle',
    source: DOTS,
    paint: {
      'circle-color': dotColors[theme].fill,
      'circle-radius': grows('radius'),
      'circle-stroke-color': dotColors[theme].rim,
      'circle-stroke-width': grows('rim'),
    },
  }
  // All in one shape: which dot was clicked is found by its place.
  const geometry = { type: 'MultiPoint' as const, coordinates: dots.map(({ lon, lat }) => [lon, lat]) }
  return {
    ...style,
    sources: { ...style.sources, [DOTS]: { type: 'geojson', data: { type: 'Feature', properties: {}, geometry } } },
    layers: [...style.layers.slice(0, at), layer, ...style.layers.slice(at)],
  }
}
