import { beforeEach, expect, test } from 'vitest'
import type { Page } from '../api/client.ts'
import { page, standIn } from '../test-standin.ts'
import { loadItem, pages, type Answer } from './pages.ts'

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

test('a page that is gone back to is pushed out last, not as the first that was opened', () => {
  many(30).forEach((one) => pages.keep(one))

  void load('Q1')
  void load('Q2')
  void load('Q1')
  pages.keep(page(31))
  pages.keep(page(32))

  expect(pages.get('Q1')).not.toBe(null)
  expect(pages.get('Q2')).not.toBe(null)
  expect(pages.get('Q3')).toBe(null)
  expect(pages.get('Q4')).toBe(null)
})

test('the page on the screen is never pushed out, however many answers come to others', () => {
  many(30).forEach((one) => pages.keep(one))

  void load('Q1')
  Array.from({ length: 40 }, (_, i) => page(i + 100)).forEach((one) => pages.keep(one))

  expect(pages.get('Q1')).not.toBe(null)
  expect(pages.get('Q110')).toBe(null)
  expect(pages.get('Q111')).not.toBe(null)
})

test('other places nearby take the place of the old ones, and nothing else', () => {
  const near = { item: { qid: 'Q9', label: 'Near', description: null, kind: 'place', hasContent: false }, location: { lat: 47.6, lon: -122.3 }, distanceMeters: 40, hook: null }
  pages.keep(page(1))

  pages.replaceNearby('Q1', [near])
  pages.replaceNearby('Q2', [near])

  expect(pages.get('Q1')).toEqual(page(1, { nearby: [near] }))
  expect(pages.get('Q2')).toBe(null)
})

const load = (qid: string) =>
  loadItem({ params: { qid }, request: new Request('http://app.test/') } as unknown as Parameters<typeof loadItem>[0])
    .found as Promise<Answer>

test('an answer that comes late does not replace the page that is held', async () => {
  const calls = standIn()
  const first = load('Q1')
  const second = load('Q1')

  calls[1]!.answer(page(1, { label: 'Newer' }))
  await second
  calls[0]!.answer(page(1, { label: 'Older' }))

  expect(((await first) as Page).label).toBe('Newer')
  expect(pages.get('Q1')!.label).toBe('Newer')
})
