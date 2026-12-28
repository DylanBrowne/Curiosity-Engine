import { expect, test } from 'vitest'
import { covered, free, onEarth } from './padding.ts'

const shore = { low: 190, widest: 222, foot: 120 }

test('a phone keeps clear of the zoom buttons, and of the shore at its foot', () => {
  expect(covered(true, 345, 360, shore)).toEqual({ top: 46, bottom: 214, left: 34, right: 74 })
  expect(covered(true, 345, 360, { ...shore, foot: 160 }).bottom).toBe(242)
})

test.each([
  [936, 1440, { top: 86, bottom: 104, left: 246, right: 134 }],
  [800, 1280, { top: 86, bottom: 140, left: 246, right: 134 }],
  [1409, 1920, { top: 86, bottom: 104, left: 244, right: 180 }],
])('a map of %i px in a window of %i px', (width, window_, padding) => {
  expect(covered(false, width, window_, shore)).toEqual(padding)
})

test('on a small map only what is really covered counts', () => {
  expect(covered(false, 511, 900, shore)).toEqual({ top: 86, bottom: 140, left: 244, right: 80 })
})

test('padding that leaves no room is made smaller', () => {
  expect(free({ top: 86, bottom: 140, left: 246, right: 134 }, 936, 612)).toEqual({ top: 86, bottom: 140, left: 246, right: 134 })

  const small = free({ top: 0, bottom: 0, left: 300, right: 100 }, 280, 600)

  expect(small.left).toBe(150)
  expect(small.right).toBe(50)
  expect(free({ top: 40, bottom: 40, left: 0, right: 0 }, 300, 50)).toEqual({ top: 0, bottom: 0, left: 0, right: 0 })
})

test('sides beyond the limits come back to them', () => {
  expect(onEarth({ west: -181, south: -91, east: 181, north: 91 })).toEqual({ west: -180, south: -90, east: 180, north: 90 })
  expect(onEarth({ west: -122.4, south: 47.5, east: -122.2, north: 47.7 })).toEqual({ west: -122.4, south: 47.5, east: -122.2, north: 47.7 })
})
