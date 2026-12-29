import { beforeEach, expect, test } from 'vitest'
import { answer, card, cards, standIn } from '../test-standin.ts'
import { nextSet } from './next.ts'
import { sets } from './sets.ts'

const section = { west: -122.4, south: 47.5, east: -122.2, north: 47.7 }
const excluded = (url: URL) => url.searchParams.get('exclude')?.split(',') ?? []

beforeEach(() => sets.clear())

async function next(ask: Parameters<typeof nextSet>[0] = { section }) {
  const set = await nextSet(ask)
  if (typeof set === 'string') throw new Error(`expected a set, got '${set}'`)
  return set
}

test('leavesOutWhatWasShown', async () => {
  const calls = standIn((_, n) => answer(cards(n * 8 + 1, 8)))

  await next()
  await next()

  expect(excluded(calls[0]!.url)).toEqual([])
  expect(excluded(calls[1]!.url)).toEqual(cards(1, 8).map((c) => c.qid))
})

test('leavesOutWhatWasShown: at most the newest 400', async () => {
  const calls = standIn((_, n) => answer(cards(n * 8 + 1, 8)))

  for (let i = 0; i < 52; i++) await next()

  // 51 sets came before the last request: 408 places, of which the first 8 are forgotten.
  const last = excluded(calls[51]!.url)
  expect(last).toHaveLength(400)
  expect(last[0]).toBe('Q9')
  expect(last.at(-1)).toBe('Q408')
})

test('saysWhenTheLastOnesCame', async () => {
  standIn((_, n) => answer(cards(n * 8 + 1, 8), n === 0 ? 3 : 0))

  expect((await next()).notice).toBe(null)
  expect((await next()).notice).toBe('last')
})

test('startsOver: forgets this section only and asks once more', async () => {
  const far = card(99, { location: { lat: 46, lon: -122.3 } })
  const calls = standIn((_, n) => [answer([far]), answer(cards(1, 2)), answer([], 0, 2), answer(cards(1, 2), 0, 2)][n])
  await next({ section: null })
  await next()

  const again = await next()

  expect(calls).toHaveLength(4)
  expect(excluded(calls[2]!.url)).toEqual(['Q99', 'Q1', 'Q2'])
  expect(excluded(calls[3]!.url)).toEqual(['Q99'])
  // Also the last ones, but that they start over is what the reader has to know.
  expect(again.notice).toBe('startedOver')
})

test('startsOver: the whole region forgets all', async () => {
  const calls = standIn((_, n) => [answer(cards(1, 2)), answer([], 0, 2), answer(cards(1, 2))][n])
  await next({ section: null })

  await next({ section: null })

  expect(excluded(calls[2]!.url)).toEqual([])
  expect(calls[2]!.url.searchParams.has('west')).toBe(false)
})

test('startsOver: a failed second request forgets nothing, so trying again still says so', async () => {
  const calls = standIn((_, n) => [answer(cards(1, 2)), answer([], 0, 2), 503, answer([], 0, 2), answer(cards(1, 2), 0, 2)][n])
  await next()

  await expect(nextSet({ section })).rejects.toThrow()
  expect(sets.shown()).toEqual(['Q1', 'Q2'])

  expect((await next()).notice).toBe('startedOver')
  expect(excluded(calls[4]!.url)).toEqual([])
})

test('emptyIsEmpty', async () => {
  const calls = standIn(() => answer([], 0, 0))

  expect(await nextSet({ section })).toBe('empty')

  expect(calls).toHaveLength(1)
  expect(sets.lastShown()).toBe(null)
  expect(sets.shown()).toEqual([])
})

test('a canceled request stores nothing, even if its answer came', async () => {
  const calls = standIn()
  const stop = new AbortController()
  const pending = nextSet({ section }, stop.signal)

  calls[0]!.answer(answer(cards(1, 8)))
  stop.abort()

  await expect(pending).rejects.toThrow()
  expect(sets.lastShown()).toBe(null)
})

test('selectsAGoodFirst', async () => {
  const bare = card(1, { hook: null, image: null })
  const hooked = card(2, { image: null })
  const full = card(3)
  // All there is, so that the last one, which asks for a place, is not asked for again.
  standIn((_, n) => answer([[bare, hooked, full], [bare, hooked], [bare], [bare, hooked, full]][n]!, 0, 3))

  expect((await next()).selected).toBe('Q3')
  expect((await next()).selected).toBe('Q2')
  expect((await next()).selected).toBe('Q1')
  expect((await next({ section, include: 'Q1' })).selected).toBe('Q1')
})

test('the set is stored with its section', async () => {
  standIn(() => answer(cards(1, 8)))

  const set = await next()

  expect(sets.get(set.id)).toEqual(set)
  expect(set.section).toEqual(section)
  expect(set.view).toBe(null)
})

// "Show on the map" asks for a place, so 7 others come with it, also if they were shown before.
/** Q501 to Q507 in the section and Q99 far from it, all shown. */
async function shownBefore() {
  const far = card(99, { location: { lat: 46, lon: -122.3 } })
  standIn((_, n) => answer(n === 0 ? [far] : cards(501, 7)))
  await next({ section: null })
  await next()
}
const HERE = card(1)

test('include: too few are asked for again, leaving out only what was shown elsewhere', async () => {
  await shownBefore()
  const calls = standIn((_, n) => (n === 0 ? answer([HERE], 0, 20) : answer([HERE, ...cards(501, 7)], 0, 20)))

  const set = await next({ section, include: 'Q1' })

  expect(calls).toHaveLength(2)
  expect(excluded(calls[0]!.url)).toContain('Q501')
  expect(excluded(calls[1]!.url)).toEqual(['Q99'])
  expect(calls[1]!.url.searchParams.get('include')).toBe('Q1')
  expect(set.places).toHaveLength(8)
  expect(set.selected).toBe('Q1')
  expect(set.notice).toBe(null)
  // Nothing is forgotten: "Search this area" goes on by its own rule.
  expect(sets.shown()).toEqual(['Q99', 'Q1', ...cards(501, 7).map((one) => one.qid)])
})

test('include: the second answer brings no message, also if it is all there is', async () => {
  await shownBefore()
  standIn((_, n) => (n === 0 ? answer([HERE], 0, 9) : answer([HERE, ...cards(501, 4)], 0, 5)))

  expect((await next({ section, include: 'Q1' })).notice).toBe(null)
})

test('include: a failed second request stores nothing', async () => {
  await shownBefore()
  const before = [sets.shown(), sets.lastShown()!.id]
  standIn((_, n) => (n === 0 ? answer([HERE], 0, 20) : 503))

  await expect(nextSet({ section, include: 'Q1' })).rejects.toThrow()

  expect([sets.shown(), sets.lastShown()!.id]).toEqual(before)
})

test.each([
  ['is alone', 1],
  ['has 4 others', 5],
])('include: a place that %s asks once and shows all there are', async (_, total) => {
  await shownBefore()
  const calls = standIn(() => answer(cards(1, total), 0, total))

  expect((await next({ section, include: 'Q1' })).places).toHaveLength(total)
  expect(calls).toHaveLength(1)
})

test('include: 8 at once ask once, and may say that they are the last', async () => {
  const calls = standIn(() => answer(cards(1, 8), 0, 20))

  expect((await next({ section, include: 'Q1' })).notice).toBe('last')
  expect(calls).toHaveLength(1)
})

test('a sentence that is given goes with the set, before the one about the last places', async () => {
  standIn(() => answer(cards(1, 8), 0))

  expect((await next({ section, notice: 'nothingAround' })).notice).toBe('nothingAround')
  expect(sets.lastShown()!.notice).toBe('nothingAround')
})

test('a set around the reader is marked so', async () => {
  standIn((_, n) => answer(cards(n * 8 + 1, 8)))

  expect((await next({ section, around: true })).around).toBe(true)
  expect((await next()).around).toBeUndefined()
})

test('an answer that is no longer wanted is dropped: nothing is stored and nothing more is asked', async () => {
  // As the last of a part that starts over, which would ask a second time.
  const calls = standIn(() => answer([], 0, 2))

  expect(await nextSet({ section, unwanted: () => true })).toBe('dropped')

  expect(calls).toHaveLength(1)
  expect(sets.lastShown()).toBe(null)
  expect(sets.shown()).toEqual([])
})

test('a sentence can be chosen once the answer is there', async () => {
  const calls = standIn()
  let notice: 'opensHere' | undefined = 'opensHere'
  const coming = nextSet({ section, notice: () => notice })

  notice = undefined
  calls[0]!.answer(answer(cards(1, 8)))

  expect(await coming).toMatchObject({ notice: null })
})
