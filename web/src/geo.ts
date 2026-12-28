import { words } from './words.ts'

export type Point = { lat: number; lon: number }
export type Section = { west: number; south: number; east: number; north: number }

export const DOWNTOWN: Point = { lat: 47.608, lon: -122.335 }

const EARTH_METERS = 6_371_000
const METERS_PER_DEGREE = (EARTH_METERS * Math.PI) / 180
const radians = (degrees: number) => (degrees * Math.PI) / 180

/** The section that reaches about `km` from the point to each side. */
export function around(p: Point, km = 10): Section {
  const lat = (km * 1000) / METERS_PER_DEGREE
  // A degree of longitude gets shorter toward the poles.
  const lon = lat / Math.cos(radians(p.lat))
  return outward({ west: p.lon - lon, south: p.lat - lat, east: p.lon + lon, north: p.lat + lat })
}

// Compared after rounding, so that a side that already has 3 decimals stays as it is. Multiplying
// and then rounding down would move -122.469 one step further.
function down(degrees: number): number {
  const nearest = Math.round(degrees * 1000)
  return nearest / 1000 <= degrees ? nearest / 1000 : (nearest - 1) / 1000
}

const up = (degrees: number) => -down(-degrees)
const within = (degrees: number, limit: number) => Math.min(Math.max(degrees, -limit), limit)

/** Sides with 3 decimals (about 100 m), never inside the given ones, so they do not tell where exactly one is. */
export function outward(s: Section): Section {
  return {
    west: within(down(s.west), 180),
    south: within(down(s.south), 90),
    east: within(up(s.east), 180),
    north: within(up(s.north), 90),
  }
}

export function contains(s: Section, p: Point): boolean {
  return p.lon >= s.west && p.lon <= s.east && p.lat >= s.south && p.lat <= s.north
}

/** The straight line between two points, not the way by road. */
export function meters(a: Point, b: Point): number {
  const half =
    Math.sin(radians(b.lat - a.lat) / 2) ** 2 +
    Math.cos(radians(a.lat)) * Math.cos(radians(b.lat)) * Math.sin(radians(b.lon - a.lon) / 2) ** 2
  return 2 * EARTH_METERS * Math.asin(Math.sqrt(half))
}

const METERS_PER_MILE = 1609.344
const METERS_PER_FOOT = 0.3048

const toTens = (value: number) => Math.round(value / 10) * 10
// One decimal below 10, none from there on. Rounded first, so that 9.96 is not written "10.0".
const short = (value: number) => (Math.round(value * 10) < 100 ? value.toFixed(1) : String(Math.round(value)))

/** A distance as a reader says it. Below a tenth of a mile or one kilometer in the small unit. */
export function distance(meters: number, unit: 'mi' | 'km'): string {
  if (unit === 'mi') {
    const miles = meters / METERS_PER_MILE
    return miles < 0.1 ? words.distance.feet(toTens(meters / METERS_PER_FOOT)) : words.distance.miles(short(miles))
  }
  const rounded = toTens(meters)
  return rounded < 1000 ? words.distance.meters(rounded) : words.distance.kilometers(short(meters / 1000))
}
