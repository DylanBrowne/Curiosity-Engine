import type { Point, Section } from '../geo.ts'

/** The smallest section that holds all the points. */
export function boundsOf(points: Point[]): Section {
  const lats = points.map((point) => point.lat)
  const lons = points.map((point) => point.lon)
  return { west: Math.min(...lons), south: Math.min(...lats), east: Math.max(...lons), north: Math.max(...lats) }
}
