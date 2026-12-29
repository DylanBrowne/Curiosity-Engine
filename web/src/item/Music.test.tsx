import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, expect, test } from 'vitest'
import type { Moment } from '../api/client.ts'
import { mixed, openApp, page, settle, standIn } from '../test-standin.ts'
import { pages } from './pages.ts'

beforeEach(() => pages.clear())

function moment(number: number, change: Partial<Moment> = {}): Moment {
  return {
    kind: 'release',
    text: `“Album ${number}” by Band ${number} was recorded here in 1992.`,
    title: `Album ${number}`,
    artistName: `Band ${number}`,
    artistQid: `Q${number + 100}`,
    on: '1992',
    source: { name: 'MusicBrainz', url: `https://musicbrainz.org/release/${number}`, license: 'CC0-1.0', licenseUrl: null },
    ...change,
  }
}

const music = () => screen.queryByRole('heading', { name: 'Music' })?.closest('section') ?? null
const rows = () => within(music()!).getAllByRole('listitem').map((one) => one.textContent)
const linkTo = (name: string) => within(music()!).queryByRole('link', { name })
const credit = () => music()!.querySelector('.credit')!

async function show(moments: Moment[], change = {}) {
  standIn(() => page(1, { music: moments, ...change }))
  await openApp()
}

test('musicTheHookTellsIsLeftOut', async () => {
  const told = moment(1)

  await show([told, moment(2)], { hook: { kind: 'music', text: told.text, source: told.source } })

  expect(rows()).toEqual([moment(2).text])
  expect(credit().textContent).toBe('From MusicBrainz: Album 2')
})

test('a hook that is not shown leaves the music in the list', async () => {
  const told = moment(1)

  await show([told], { suggested: false, hook: { kind: 'music', text: told.text, source: told.source } })

  expect(rows()).toEqual([told.text])
})

test('there is no part for music if nothing is left', async () => {
  const told = moment(1)

  await show([told], { hook: { kind: 'music', text: told.text, source: told.source } })

  expect(music()).toBe(null)
})

test('an artist with a page is a link, which leads there', async () => {
  const calls = standIn((url) => (url.pathname.endsWith('Q1') ? page(1, { music: [moment(1)] }) : page(101)))
  await openApp()
  expect(linkTo('Band 1')!.getAttribute('href')).toBe('/items/Q101')
  expect(rows()).toEqual([moment(1).text])

  await userEvent.click(linkTo('Band 1')!)
  await settle()

  expect(calls[1]!.url.pathname).toBe('/api/v1/items/Q101')
})

test.each([
  ['starts', 'Band 1 recorded here in 1992.'],
  ['ends', 'The first to record here was Band 1'],
])('a sentence that %s with the artist leaves no empty element beside the link', async (_, text) => {
  await show([moment(1, { text, title: null })])

  expect(rows()).toEqual([text])
  const parts = [...within(music()!).getByRole('listitem').children]
  expect(parts.map((part) => part.textContent)).not.toContain('')
  expect(mixed(music()!)).toEqual([])
})

test('an artist without a page is no link', async () => {
  await show([moment(1, { artistQid: null })])

  expect(linkTo('Band 1')).toBe(null)
  expect(rows()).toEqual([moment(1).text])
})

test('the link is on the name after the title, not on the one in it', async () => {
  await show([moment(1, { title: 'Nirvana', artistName: 'Nirvana', text: '“Nirvana” by Nirvana was recorded here.' })])

  expect(music()!.querySelector('.rows a')!.previousSibling!.textContent).toBe('“Nirvana” by ')
  expect(rows()).toEqual(['“Nirvana” by Nirvana was recorded here.'])
})

test('a sentence without the name has the link after it', async () => {
  await show([moment(1, { text: 'A recording was made here.' })])

  expect(linkTo('Band 1')).not.toBe(null)
  expect(rows()).toEqual(['A recording was made here. Band 1'])
  // A browser's translation breaks text that stands beside an element.
  expect(mixed(music()!)).toEqual([])
})

test('each entry has its link in the one line of credit, a session by its artist', async () => {
  await show([moment(1), moment(2, { kind: 'session', title: null, text: 'Band 2 recorded here.' })])

  expect(credit().textContent).toBe('From MusicBrainz: Album 1, Band 2')
  expect(within(credit() as HTMLElement).getByRole('link', { name: 'Album 1' }).getAttribute('href')).toBe('https://musicbrainz.org/release/1')
  expect(within(credit() as HTMLElement).getByRole('link', { name: 'Band 2' }).getAttribute('href')).toBe('https://musicbrainz.org/release/2')
})
