import { expect, test } from 'vitest'
import { relationWord } from './relations.ts'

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
