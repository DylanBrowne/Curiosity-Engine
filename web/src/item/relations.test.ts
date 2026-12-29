import { expect, test } from 'vitest'
import type { Trail } from '../api/client.ts'
import { link, trail } from '../test-standin.ts'
import { words } from '../words.ts'
import { alsoWord, connections, laterWord, relationWord } from './relations.ts'

test.each([
  ['recorded_here', 'Recorded here', 'Recorded at'],
  ['architect', 'Designed by', 'Designed'],
  ['creator', 'Made by', 'Made'],
  ['named_after', 'Named after', 'Gave its name to'],
  ['commemorates', 'Remembers', 'Remembered by'],
  ['main_subject', 'About', 'Is the subject of'],
  ['genre', 'Genre', 'Examples'],
  ['architectural_style', 'Style', 'Built in this style'],
  ['part_of', 'Part of', 'Includes'],
  ['nearby', 'Close to', 'Close to'],
])('everyRelationBothWays: %s', (relation, out, into) => {
  expect(relationWord(relation, 'out')).toBe(out)
  expect(relationWord(relation, 'in')).toBe(into)
})

test.each([
  ['painted_by', 'out'],
  ['toString', 'in'],
  ['architect', 'sideways'],
])('everyRelationBothWays: %s %s is unknown', (relation, direction) => {
  expect(relationWord(relation, direction)).toBe('Connected with')
})

const also = [
  ['recorded_here', 'Also recorded here', 'Also recorded at'],
  ['architect', 'Also designed by', 'Also designed'],
  ['creator', 'Also made by', 'Also made'],
  ['named_after', 'Also named after', 'Also gave its name to'],
  ['commemorates', 'Also remembers', 'Also remembered by'],
  ['main_subject', 'Also about', 'Also the subject of'],
  ['genre', 'Also of the genre', 'Other examples'],
  ['architectural_style', 'Also in the style', 'Also built in this style'],
  ['part_of', 'Also part of', 'Also includes'],
  // Never the way back to where a trail started, so the plain word.
  ['nearby', 'Close to', 'Close to'],
] as const

test.each(also)('alsoBothWays: %s', (relation, out, into) => {
  expect(alsoWord(relation, 'out')).toBe(out)
  expect(alsoWord(relation, 'in')).toBe(into)
})

test('alsoBothWays: every relation that has a word is in this list', () => {
  expect(also.map(([relation]) => relation).sort()).toEqual(Object.keys(words.relations).sort())
})

test.each([
  ['painted_by', 'out'],
  ['toString', 'in'],
  ['architect', 'sideways'],
])('alsoBothWays: %s %s is unknown', (relation, direction) => {
  expect(alsoWord(relation, direction)).toBe('Connected with')
})

// A further step after a comma: in lower case, and four of them in other words to make a sentence.
const later = [
  ['recorded_here', 'recorded here', 'recorded at'],
  ['architect', 'designed by', 'designed'],
  ['creator', 'made by', 'made'],
  ['named_after', 'named after', 'gave its name to'],
  ['commemorates', 'remembers', 'remembered by'],
  ['main_subject', 'about', 'the subject of'],
  ['genre', 'of the genre', 'for example'],
  ['architectural_style', 'in the style', 'built in this style'],
  ['part_of', 'part of', 'includes'],
  ['nearby', 'close to', 'close to'],
] as const

test.each(later)('afterACommaBothWays: %s', (relation, out, into) => {
  expect(laterWord(relation, 'out')).toBe(out)
  expect(laterWord(relation, 'in')).toBe(into)
})

test('afterACommaBothWays: every relation that has a word is in this list', () => {
  expect(later.map(([relation]) => relation).sort()).toEqual(Object.keys(words.relations).sort())
})

test.each([
  ['painted_by', 'out'],
  ['toString', 'in'],
  ['architect', 'sideways'],
])('afterACommaBothWays: %s %s is unknown', (relation, direction) => {
  expect(laterWord(relation, direction)).toBe('connected with')
})

/** The lines below the only link of a page, each as the numbers of its steps after the first. */
const lines = (trails: Trail[]) =>
  connections([link('part_of', 'out', 2)], trails)[0]!.rows[0]!.lines.map((line) => [...line.way, ...line.ends].map((step) => step.item.qid))

const first = link('part_of', 'out', 2)
const library = link('part_of', 'in', 3)
const longer = trail(first, library, link('part_of', 'in', 9))

test('repeatedEnd: a line of two steps that a longer line says is left out', () => {
  expect(lines([trail(first, library), longer])).toEqual([['Q3', 'Q9']])
  // Whichever of the two comes first.
  expect(lines([longer, trail(first, library)])).toEqual([['Q3', 'Q9']])
})

test('repeatedEnd: of several ends only the repeated one goes', () => {
  const trails = [3, 4, 5].map((number) => trail(first, link('part_of', 'in', number)))

  expect(lines([...trails, longer])).toEqual([['Q4', 'Q5'], ['Q3', 'Q9']])
})

test.each([
  ['under another relation', link('architect', 'in', 3)],
  ['the other way round', link('part_of', 'out', 3)],
])('repeatedEnd: the same item %s stays', (_, end) => {
  expect(lines([trail(first, end), longer])).toEqual([['Q3'], ['Q3', 'Q9']])
})

test('repeatedEnd: a longer line below another link takes nothing away', () => {
  const other = link('part_of', 'out', 7)

  const [term] = connections([first, other], [trail(first, library), trail(other, library, link('part_of', 'in', 9))])

  expect(term!.rows.map((row) => row.lines.length)).toEqual([1, 1])
})
