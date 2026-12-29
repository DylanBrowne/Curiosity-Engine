import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, expect, test } from 'vitest'
import type { Link, Page } from '../api/client.ts'
import { link, mixed, musicBrainz, openApp, page, settle, standIn, trail } from '../test-standin.ts'
import { pages } from './pages.ts'

beforeEach(() => pages.clear())

const connected = () => screen.queryByRole('heading', { name: 'Connected' })?.closest('section') ?? null

async function show(change: Partial<Page>) {
  const calls = standIn((url) => (url.pathname === '/api/v1/items/Q1' ? page(1, change) : undefined))
  await openApp()
  return calls
}

/** The part as a person reads it: each word with its rows, and in each row the link and the trails below it. */
function read() {
  const words: [string, string[][]][] = []
  for (const one of connected()!.querySelectorAll('dt, dd')) {
    if (one.tagName === 'DT') words.push([one.textContent, []])
    else words.at(-1)![1].push([...one.children].map((part) => part.textContent))
  }
  return words
}

const credits = () => [...connected()!.querySelectorAll('.credit')].map((one) => one.textContent)
const data = () => document.querySelector('.page > .data')!.textContent

const named = (step: Link, label: string): Link => ({ ...step, item: { ...step.item, label } })

test('groupedByWhatTheySay: links with the same word stand under one term, in the order of the API', async () => {
  await show({
    connected: [link('recorded_here', 'out', 2), link('architect', 'out', 3), link('recorded_here', 'out', 4), link('painted', 'in', 5)],
    connectedTotal: 4,
  })

  expect(read()).toEqual([
    ['Recorded here', [['Item 2'], ['Item 4']]],
    ['Designed by', [['Item 3']]],
    ['Connected with', [['Item 5']]],
  ])
  expect(within(connected()!).getByRole('link', { name: 'Item 3' }).getAttribute('href')).toBe('/items/Q3')
  expect(connected()!.textContent).not.toContain('connections')
})

test('groupedByWhatTheySay: says how many there are if not all are shown', async () => {
  await show({ connected: Array.from({ length: 20 }, (_, i) => link('genre', 'in', i + 2)), connectedTotal: 57 })

  expect(within(connected()!).getByText('20 of 57 connections')).toBeTruthy()
})

test('a link leads to the page of the item', async () => {
  const calls = await show({ connected: [link('part_of', 'out', 2)] })

  await userEvent.click(within(connected()!).getByRole('link', { name: 'Item 2' }))
  await settle()

  expect(calls[1]!.url.pathname).toBe('/api/v1/items/Q2')
})

test('trailsContinueALink: the second step stands below its link, with "Also" if it is the first turned around', async () => {
  const first = link('recorded_here', 'out', 2)

  await show({
    connected: [first, link('recorded_here', 'out', 3)],
    trails: [trail(first, link('recorded_here', 'in', 4)), trail(first, link('part_of', 'in', 5)), trail(first, link('recorded_here', 'out', 6))],
  })

  expect(read()).toEqual([
    ['Recorded here', [['Item 2', 'Also recorded at Item 4', 'Includes Item 5', 'Recorded here Item 6'], ['Item 3']]],
  ])
  expect(within(connected()!).getByRole('link', { name: 'Item 4' }).getAttribute('href')).toBe('/items/Q4')
  expect(mixed(connected()!)).toEqual([])
})

test('trailsContinueALink: second steps that say the same share one line', async () => {
  const first = link('architect', 'out', 2)

  await show({
    connected: [first],
    trails: [3, 4, 5].map((number) => trail(first, link('architect', 'in', number))).concat(trail(first, link('nearby', 'out', 6))),
  })

  expect(read()).toEqual([['Designed by', [['Item 2', 'Also designed Item 3, Item 4 and Item 5', 'Close to Item 6']]]])
})

test('trailsContinueALink: a third step follows after a comma, and trails with the same way there share the line', async () => {
  const first = link('recorded_here', 'in', 2)
  const second = link('architect', 'out', 3)

  await show({
    connected: [first],
    trails: [
      trail(first, second, link('architect', 'in', 4)),
      trail(first, second, link('part_of', 'out', 5)),
      trail(first, second, link('architect', 'in', 6)),
      // Another second step, and one with the same item that says something else.
      trail(first, link('architect', 'out', 7), link('architect', 'in', 8)),
      trail(first, link('creator', 'out', 3), link('architect', 'in', 9)),
      trail(first, link('recorded_here', 'out', 10), link('part_of', 'out', 11)),
    ],
  })

  expect(read()).toEqual([
    [
      'Recorded at',
      [
        [
          'Item 2',
          'Designed by Item 3, designed Item 4 and Item 6',
          'Designed by Item 3, part of Item 5',
          'Designed by Item 7, designed Item 8',
          'Made by Item 3, designed Item 9',
          'Also recorded here Item 10, part of Item 11',
        ],
      ],
    ],
  ])
  expect(mixed(connected()!)).toEqual([])
})

test('trailsContinueALink: a trail whose first link is not shown gets a row of its own', async () => {
  const unshown = link('architect', 'out', 8)

  await show({
    connected: [link('genre', 'out', 2), link('architect', 'out', 3)],
    connectedTotal: 9,
    trails: [
      trail(unshown, link('architect', 'in', 4)),
      trail(unshown, link('architect', 'in', 5)),
      trail(link('named_after', 'in', 6), link('part_of', 'out', 7)),
    ],
  })

  expect(read()).toEqual([
    ['Genre', [['Item 2']]],
    ['Designed by', [['Item 3'], ['Item 8', 'Also designed Item 4 and Item 5']]],
    ['Gave its name to', [['Item 6', 'Part of Item 7']]],
  ])
  // Only the links of the API are counted.
  expect(within(connected()!).getByText('2 of 9 connections')).toBeTruthy()
})

// As the live API gives the page of Snoqualmie (Q1000951): most trails start at a place close by,
// which is no link of the page.
test('trailsContinueALink: the trails that start close by, as on the page of Snoqualmie', async () => {
  const classic = named(link('nearby', 'out', 2), 'Boeing Classic')
  const museum = named(link('nearby', 'out', 3), 'Northwest Railway Museum')
  const victorian = named(link('architectural_style', 'out', 4), 'Victorian architecture')

  await show({
    connected: [named(link('named_after', 'in', 5), 'Snoqualmie Falls')],
    connectedTotal: 1,
    trails: [
      trail(named(link('named_after', 'in', 5), 'Snoqualmie Falls'), classic),
      trail(museum, victorian, named(link('architectural_style', 'in', 6), 'Victorian Apartments')),
      trail(museum, victorian, named(link('architectural_style', 'in', 7), 'Neely Mansion')),
    ],
  })

  expect(read()).toEqual([
    ['Gave its name to', [['Snoqualmie Falls', 'Close to Boeing Classic']]],
    ['Close to', [['Northwest Railway Museum', 'Style Victorian architecture, built in this style Victorian Apartments and Neely Mansion']]],
  ])
})

test('trailsContinueALink: a trail of one step shows nothing', async () => {
  await show({ trails: [trail(link('architect', 'out', 2, musicBrainz(2))), trail()] })

  expect(connected()).toBe(null)
  expect(data()).toBe('Names, descriptions and positions from Wikidata')
})

test.each([
  ['genre', 'in', 'for example'],
  ['genre', 'out', 'of the genre'],
  ['architectural_style', 'out', 'in the style'],
  ['main_subject', 'in', 'the subject of'],
])('afterACommaBothWays: a third step of %s %s reads on as a sentence', async (relation, direction, said) => {
  const first = link('recorded_here', 'out', 2)

  await show({ connected: [first], trails: [trail(first, link('part_of', 'out', 3), link(relation, direction, 4))] })

  expect(read()[0]![1]).toEqual([['Item 2', `Part of Item 3, ${said} Item 4`]])
})

test.each([
  ['genre', 'in', 'Other examples Item 3'],
  ['architectural_style', 'out', 'Also in the style Item 3'],
  ['main_subject', 'in', 'Also the subject of Item 3'],
])('alsoBothWays: the line for %s %s is a sentence', async (relation, direction, line) => {
  const first = link(relation, direction === 'in' ? 'out' : 'in', 2)

  await show({ connected: [first], trails: [trail(first, link(relation, direction, 3))] })

  expect(read()[0]![1]).toEqual([['Item 2', line]])
})

test('repeatedEnd: the step is said once, and the one whose line was left out stays credited', async () => {
  const first = link('named_after', 'in', 2)
  // The same step twice, from two sources: only the trail that gets no line of its own has MusicBrainz.
  const leftOut = link('part_of', 'out', 3, musicBrainz(3))
  const longer = trail(first, link('part_of', 'out', 3), link('part_of', 'in', 4))

  await show({ connected: [first], trails: [trail(first, leftOut), longer] })

  expect(read()).toEqual([['Gave its name to', [['Item 2', 'Part of Item 3, includes Item 4']]]])
  expect(credits()).toEqual(['From MusicBrainz: Item 3'])
})

test('aLinkNamesAnotherSource: one line with each source, and each item once for each address', async () => {
  const other = { name: 'Elsewhere', url: 'https://elsewhere.test/9', license: 'CC0-1.0', licenseUrl: null }
  const first = link('recorded_here', 'out', 2, musicBrainz(1))

  await show({
    connected: [first, link('architect', 'out', 3), link('genre', 'out', 4, other)],
    trails: [
      // One address for two items, as all sessions at a place have: each of them is credited.
      trail(first, link('recorded_here', 'in', 5, musicBrainz(1))),
      // The same item with the same address again stands once.
      trail(first, link('recorded_here', 'in', 5, musicBrainz(1))),
      trail(first, link('recorded_here', 'in', 6, musicBrainz(6))),
      trail(link('part_of', 'out', 7), link('part_of', 'in', 8, musicBrainz(8))),
    ],
  })

  expect(credits()).toEqual(['From MusicBrainz: Item 2, Item 5, Item 6, Item 8. From Elsewhere: Item 4'])
  const credit = connected()!.querySelector<HTMLElement>('.credit')!
  expect(within(credit).getByRole('link', { name: 'Item 5' }).getAttribute('href')).toBe('https://musicbrainz.org/release/1')
  expect(within(credit).getByRole('link', { name: 'Item 6' }).getAttribute('href')).toBe('https://musicbrainz.org/release/6')
  expect(within(credit).getByRole('link', { name: 'Item 4' }).getAttribute('href')).toBe('https://elsewhere.test/9')
  expect(mixed(connected()!)).toEqual([])
  expect(data()).toBe('Names, descriptions, positions and connections from Wikidata')
})

test('aLinkNamesAnotherSource: links from Wikidata have no line of their own, and Wikidata stands once', async () => {
  await show({ connected: [link('genre', 'out', 2)] })

  expect(credits()).toEqual([])
  expect(screen.getAllByRole('link', { name: 'Wikidata' })).toHaveLength(1)
})

test.each([
  ['a topic', { kind: 'topic', suggested: false, location: null }],
  ['a place that is not suggested', { suggested: false }],
])('connections are there for %s', async (_, change) => {
  await show({ ...change, connected: [link('genre', 'out', 2)] })

  expect(connected()).not.toBe(null)
  expect(data()).toBe('Names, descriptions and connections from Wikidata')
})

test('there is no part without links and trails', async () => {
  await show({})

  expect(connected()).toBe(null)
})

test('names from outside are never read as HTML', async () => {
  const first = named(link('genre', 'out', 2, musicBrainz(2)), '<b>x</b>')

  await show({ connected: [first] })

  expect(read()).toEqual([['Genre', [['<b>x</b>']]]])
  expect(connected()!.querySelector('b')).toBe(null)
})
