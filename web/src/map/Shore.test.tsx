import { describe, expect, test } from 'vitest'
import { outline, reach } from './outline.ts'

describe.each([320, 900, 2560])('at %i px', (width) => {
  test.each([
    ['standing', false],
    ['lying', true],
  ])('%s: one closed path for each sheet', (_, lying) => {
    const paths = outline(width, 640, lying)

    expect(paths).toHaveLength(7)
    for (const path of paths) {
      expect(path.startsWith('M')).toBe(true)
      expect(path.endsWith('Z')).toBe(true)
      expect(path).not.toMatch(/NaN|Infinity|undefined/)
    }
  })
})

test('a standing shore reaches in from the left, a lying one from below', () => {
  const standing = reach(900, 640, false)
  expect(standing.low).toBeGreaterThan(100)
  expect(standing.widest).toBeGreaterThanOrEqual(standing.low)
  expect(standing.foot).toBe(0)

  const lying = reach(360, 450, true)
  expect(lying.foot).toBeGreaterThan(50)
  expect(lying.widest).toBe(0)
})
