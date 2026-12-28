import { describe, expect, test } from 'vitest'
import { DOWNTOWN, around, contains, distance, meters, outward } from './geo.ts'

test('around downtown is about 10 km to each side', () => {
  expect(around(DOWNTOWN)).toEqual({ west: -122.469, south: 47.518, east: -122.201, north: 47.698 })
})

test('around takes another distance', () => {
  const small = around(DOWNTOWN, 1)

  expect(meters(DOWNTOWN, { lat: small.north, lon: DOWNTOWN.lon })).toBeGreaterThanOrEqual(1000)
  expect(meters(DOWNTOWN, { lat: small.north, lon: DOWNTOWN.lon })).toBeLessThan(1200)
})

describe('outward', () => {
  test('never makes a section smaller', () => {
    for (let step = 0; step < 2000; step++) {
      const side = -1 + step * 0.0010007
      const wide = outward({ west: side, south: side, east: side, north: side })

      expect(wide.west).toBeLessThanOrEqual(side)
      expect(wide.south).toBeLessThanOrEqual(side)
      expect(wide.east).toBeGreaterThanOrEqual(side)
      expect(wide.north).toBeGreaterThanOrEqual(side)
      expect(wide.east - wide.west).toBeLessThan(0.0021)
    }
  })

  test('leaves what already has 3 decimals', () => {
    for (let thousandths = -123000; thousandths < -121000; thousandths++) {
      const lon = thousandths / 1000
      const lat = (thousandths + 170000) / 1000
      const section = { west: lon, south: lat, east: lon, north: lat }

      expect(outward(section)).toEqual(section)
    }
  })

  test('stops at the edges of the world', () => {
    expect(outward({ west: -181.2, south: -95, east: 190, north: 90.0001 })).toEqual({
      west: -180,
      south: -90,
      east: 180,
      north: 90,
    })
    // Each side on the far side of the world too.
    expect(outward({ west: 181, south: 95, east: -190, north: -90.0001 })).toEqual({
      west: 180,
      south: 90,
      east: -180,
      north: -90,
    })
  })
})

test('contains takes the sides along', () => {
  const section = { west: 1, south: 2, east: 3, north: 4 }

  expect(contains(section, { lat: 3, lon: 2 })).toBe(true)
  expect(contains(section, { lat: 2, lon: 1 })).toBe(true)
  expect(contains(section, { lat: 4, lon: 3 })).toBe(true)
  expect(contains(section, { lat: 4.1, lon: 2 })).toBe(false)
  expect(contains(section, { lat: 1.9, lon: 2 })).toBe(false)
  expect(contains(section, { lat: 3, lon: 0.9 })).toBe(false)
  expect(contains(section, { lat: 3, lon: 3.1 })).toBe(false)
})

test('meters is the straight line over the globe', () => {
  // One degree of latitude is about 111 km, one of longitude at 60 degrees north half of that.
  expect(meters({ lat: 0, lon: 0 }, { lat: 1, lon: 0 })).toBeCloseTo(111195, -1)
  expect(meters({ lat: 60, lon: 0 }, { lat: 60, lon: 1 })).toBeCloseTo(55597, -2)
  expect(meters(DOWNTOWN, DOWNTOWN)).toBe(0)
})

test.each([
  [134, 'mi', '440 ft'],
  [322, 'mi', '0.2 mi'],
  [4600, 'mi', '2.9 mi'],
  [20000, 'mi', '12 mi'],
  [16040, 'mi', '10 mi'],
  [134, 'km', '130 m'],
  [996, 'km', '1.0 km'],
  [4600, 'km', '4.6 km'],
  [9960, 'km', '10 km'],
  [20000, 'km', '20 km'],
] as const)('%i meters in %s is %s', (length, unit, words) => {
  expect(distance(length, unit)).toBe(words)
})
