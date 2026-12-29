import { expect, test } from 'vitest'
import { cleared, covered, free, onEarth, reaches } from './padding.ts'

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

// What a browser with the usual text size shows: nothing may move for it.
const usualCovers = {
  // The button at the foot of a wide map, and of a narrower one, where it is higher up.
  wide: { top: 0, bottom: 68, right: 62 },
  narrower: { top: 0, bottom: 94, right: 62 },
  // On a phone: the credit at the top, the button above the shore, the zoom buttons nearer the edge.
  phone: { top: 25, bottom: 180, right: 54 },
}

test('with the usual text size every value is the one of the look', () => {
  expect(covered(false, 936, 1440, shore, usualCovers.wide, 16)).toEqual(covered(false, 936, 1440, shore))
  expect(covered(false, 800, 1280, shore, usualCovers.narrower, 16)).toEqual(covered(false, 800, 1280, shore))
  expect(covered(false, 511, 900, shore, usualCovers.narrower, 16)).toEqual(covered(false, 511, 900, shore))
  expect(covered(true, 390, 390, shore, usualCovers.phone, 16)).toEqual(covered(true, 390, 390, shore))
})

test('what covers more than the look left room for is kept clear, with a sign beside it', () => {
  // A sign is 1.1875rem to above and below its place, and it may reach 0.625rem beside it.
  const covers = { top: 90, bottom: 200, right: 150 }

  expect(covered(true, 390, 390, shore, covers, 32)).toEqual({ top: 128, bottom: 238, left: 38, right: 170 })
  expect(covered(false, 1200, 1440, shore, covers, 32)).toEqual({ top: 128, bottom: 238, left: 260, right: 170 })
})

test('with large text the sign at the left and at the top needs more room, also with nothing there', () => {
  expect(covered(true, 390, 390, shore, undefined, 40).left).toBe(48)
  expect(covered(false, 511, 900, shore, undefined, 40)).toMatchObject({ left: 270, right: 80 })
})

test('the small map keeps its values, and more once something covers more', () => {
  expect(cleared({ top: 72, bottom: 44, left: 32, right: 72 }, { top: 0, bottom: 25, right: 62 }, 16)).toEqual({ top: 72, bottom: 44, left: 32, right: 72 })
  expect(cleared({ top: 72, bottom: 44, left: 32, right: 72 }, { top: 0, bottom: 97, right: 130 }, 40)).toEqual({ top: 72, bottom: 145, left: 48, right: 155 })
})

test('how far what lies on a map reaches into it, from the edge it is at', () => {
  const box = { left: 100, top: 200, right: 500, bottom: 600, width: 400, height: 400 }
  const rect = (left: number, top: number, width: number, height: number) => ({ left, top, width, height, right: left + width, bottom: top + height })

  // The zoom buttons at the right, the credit at the top, a button and more credit at the foot.
  expect(reaches(box, [rect(438, 220, 42, 84)], [rect(100, 200, 400, 49), rect(120, 500, 100, 48), rect(300, 575, 200, 25)])).toEqual({ top: 49, bottom: 100, right: 62 })
  // What is not there, or has no size, covers nothing.
  expect(reaches(box, [], [rect(100, 200, 0, 0)])).toEqual({ top: 0, bottom: 0, right: 0 })
})
