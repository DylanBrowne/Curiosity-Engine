import { beforeEach, expect, test } from 'vitest'
import { page } from '../test-standin.ts'
import { pages } from './pages.ts'

beforeEach(() => pages.clear())

const many = (count: number) => Array.from({ length: count }, (_, i) => page(i + 1))

test('openedPagesAskNothing: the 31st page pushes the oldest out', () => {
  many(31).forEach((one) => pages.keep(one))

  expect(pages.get('Q1')).toBe(null)
  expect(pages.get('Q2')?.label).toBe('Place 2')
  expect(pages.get('Q31')?.label).toBe('Place 31')
})

test('a page that is kept again is the newest one', () => {
  many(30).forEach((one) => pages.keep(one))

  pages.keep(page(1))
  pages.keep(page(31))

  expect(pages.get('Q1')).not.toBe(null)
  expect(pages.get('Q2')).toBe(null)
})

test('other places nearby take the place of the old ones, and nothing else', () => {
  const near = { item: { qid: 'Q9', label: 'Near', description: null, kind: 'place', hasContent: false }, location: { lat: 47.6, lon: -122.3 }, distanceMeters: 40, hook: null }
  pages.keep(page(1))

  pages.replaceNearby('Q1', [near])
  pages.replaceNearby('Q2', [near])

  expect(pages.get('Q1')).toEqual(page(1, { nearby: [near] }))
  expect(pages.get('Q2')).toBe(null)
})
