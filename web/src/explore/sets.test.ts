import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { card } from '../test-standin.ts'
import { chosenIn, onMap, type PlaceSet } from './sets.ts'

const KEY = 'curiosity.sets.1'
const set = (number: number): PlaceSet => ({
  id: `set${number}`,
  places: [card(number), card(number + 1000, { hook: null, image: null, description: null })],
  selected: `Q${number}`,
  section: { west: -122.4, south: 47.5, east: -122.2, north: 47.7 },
  view: null,
  notice: null,
})

/** The store as a new tab, or the same one after a reload, sees it. */
async function load() {
  vi.resetModules()
  return (await import('./sets.ts')).sets
}

beforeEach(() => sessionStorage.clear())
afterEach(() => vi.restoreAllMocks())

test('keeps sets, selection and view until the tab closes', async () => {
  const sets = await load()
  sets.add(set(1))
  sets.add(set(2))
  sets.select('set1', 'Q1001')
  sets.look('set1', { center: { lat: 47.6, lon: -122.3 }, zoom: 12 })

  const after = await load()

  expect(after.get('set1')?.selected).toBe('Q1001')
  expect(after.get('set1')?.view).toEqual({ center: { lat: 47.6, lon: -122.3 }, zoom: 12 })
  expect(after.lastShown()?.id).toBe('set2')
  expect(after.shown()).toEqual(['Q1', 'Q1001', 'Q2', 'Q1002'])
})

test('a place beside the 8 is kept with its set and counts as shown, until another one is chosen', async () => {
  const sets = await load()
  sets.add(set(1))
  sets.preview('set1', card(7))

  const after = await load()
  const found = after.get('set1')!
  expect(onMap(found).map((place) => place.qid)).toEqual(['Q1', 'Q1001', 'Q7'])
  expect(chosenIn(found)?.label).toBe('Place 7')
  expect(after.shown()).toEqual(['Q1', 'Q1001', 'Q7'])

  // A click on its own sign changes nothing.
  after.select('set1', 'Q7')
  expect(chosenIn(after.get('set1')!)?.qid).toBe('Q7')
  after.preview('set1', card(8))
  expect(onMap(after.get('set1')!).map((place) => place.qid)).toEqual(['Q1', 'Q1001', 'Q8'])
  after.select('set1', 'Q1')
  expect(onMap(after.get('set1')!).map((place) => place.qid)).toEqual(['Q1', 'Q1001'])
  expect(chosenIn(after.get('set1')!)?.qid).toBe('Q1')
})

test('20 sets at most, the oldest go first', async () => {
  const sets = await load()
  for (let i = 1; i <= 21; i++) sets.add(set(i))

  expect(sets.get('set1')).toBe(null)
  expect(sets.get('set2')).not.toBe(null)
  expect(sets.lastShown()?.id).toBe('set21')
})

test('a place shown again counts as the newest', async () => {
  const sets = await load()
  sets.add(set(1))
  sets.add(set(2))
  sets.add({ ...set(1), id: 'again' })

  expect(sets.shown()).toEqual(['Q2', 'Q1002', 'Q1', 'Q1001'])
})

test.each([
  ['no JSON', '{'],
  ['another shape', '[]'],
  ['an older set without places', JSON.stringify({ sets: [{ id: 'old' }], shown: [] })],
  ['a place without a position', JSON.stringify({ sets: [{ ...set(1), places: [{ ...card(1), location: null }] }], shown: [] })],
  ['a broken place beside the 8', JSON.stringify({ sets: [{ ...set(1), beside: { qid: 'Q7' } }], shown: [] })],
  ['a shown ID without a position', JSON.stringify({ sets: [], shown: ['Q1'] })],
])('broken or older data is thrown away: %s', async (_, stored) => {
  sessionStorage.setItem(KEY, stored)

  const sets = await load()

  expect(sets.lastShown()).toBe(null)
  expect(sets.shown()).toEqual([])
})

test.each(['getItem', 'setItem'] as const)('full or forbidden storage keeps the sets in memory: %s', async (method) => {
  vi.spyOn(Storage.prototype, method).mockImplementation(() => {
    throw new Error('not allowed')
  })
  const sets = await load()

  sets.add(set(1))
  sets.select('set1', 'Q1001')

  expect(sets.get('set1')?.selected).toBe('Q1001')
  expect(sets.shown()).toEqual(['Q1', 'Q1001'])
})

test('forgets also what lies in the margin that the API was asked for', async () => {
  const sets = await load()
  const inMargin = card(1, { location: { lat: 47.6, lon: -122.4005 } })
  const outside = card(2, { location: { lat: 47.6, lon: -122.402 } })
  sets.add({ ...set(1), places: [inMargin, outside] })
  const section = { west: -122.4001, south: 47.5, east: -122.2, north: 47.7 }

  expect(sets.shownOutside(section)).toEqual(['Q2'])
  sets.forgetIn(section)

  expect(sets.shown()).toEqual(['Q2'])
})

test('clear forgets everything', async () => {
  const sets = await load()
  sets.add(set(1))

  sets.clear()

  expect((await load()).lastShown()).toBe(null)
  expect(sets.shown()).toEqual([])
})

test('a view keeps its size and whether the reader moved it', async () => {
  const view = { center: { lat: 47.6, lon: -122.3 }, zoom: 12, size: { width: 936, height: 612 }, moved: true }
  const sets = await load()
  sets.add(set(1))
  sets.look('set1', view)

  const after = await load()

  expect(after.get('set1')?.view).toEqual(view)
})

test('a view with a size that is none is thrown away', async () => {
  const view = { center: { lat: 47.6, lon: -122.3 }, zoom: 12, size: { width: 'wide' } }
  sessionStorage.setItem(KEY, JSON.stringify({ sets: [{ ...set(1), view }], shown: [] }))

  const sets = await load()

  expect(sets.lastShown()).toBe(null)
})

test('remembers the set last shown, also after a reload', async () => {
  const sets = await load()
  sets.add(set(1))
  sets.add(set(2))
  expect(sets.lastShown()?.id).toBe('set2')

  sets.see('set1')

  expect((await load()).lastShown()?.id).toBe('set1')
})

test('if the set last shown is gone, the newest stands in', async () => {
  const sets = await load()
  sets.add(set(1))
  sets.see('forgotten')

  expect(sets.lastShown()?.id).toBe('set1')
})

test('what was stored without it is still read', async () => {
  sessionStorage.setItem(KEY, JSON.stringify({ sets: [set(1), set(2)], shown: [] }))

  expect((await load()).lastShown()?.id).toBe('set2')
})

test.each(['last', 'startedOver', 'opensHere', 'notLocated', 'notAllowed', 'nothingAround'] as const)(
  'a set keeps the sentence "%s" over a reload',
  async (notice) => {
    const before = await load()
    before.add({ ...set(1), notice, around: true })

    expect((await load()).lastShown()).toMatchObject({ notice, around: true })
  },
)
