import { screen, within } from '@testing-library/react'
import { beforeEach, expect, test } from 'vitest'
import type { Book, Page } from '../api/client.ts'
import { book, link, mixed, neighbor, openApp, page, standIn } from '../test-standin.ts'
import { pages } from './pages.ts'

beforeEach(() => pages.clear())

const books = () => screen.queryByRole('heading', { name: 'Books' })?.closest('section') ?? null
const rows = () =>
  within(books()!)
    .getAllByRole('listitem')
    .map((one) => [...one.querySelectorAll('a, p span')].map((part) => part.textContent))

async function show(list: Book[], change: Partial<Page> = {}) {
  standIn(() => page(1, { books: list, ...change }))
  await openApp()
}

test('books: title, authors, year and why it is there', async () => {
  await show([book(1), book(2, { relation: 'written_by', authors: ['A', 'B'] }), book(3, { authors: ['A', 'B', 'C'] })])

  expect(rows()).toEqual([
    ['Book 1', 'Author 1', '1991', 'about the area'],
    ['Book 2', 'A and B', '1992', 'by this person'],
    ['Book 3', 'A, B and C', '1993', 'about the area'],
  ])
  expect(within(books()!).getByRole('link', { name: 'Book 1' }).getAttribute('href')).toBe('https://openlibrary.org/works/OL1W')
  expect(mixed(books()!)).toEqual([])
})

test('books: without a year or with an unknown relation nothing stands in their place', async () => {
  await show([book(1, { firstPublishYear: null, relation: 'quotes' }), book(2, { relation: 'toString' })])

  expect(rows()).toEqual([
    ['Book 1', 'Author 1'],
    ['Book 2', 'Author 2', '1992'],
  ])
})

test('books: Open Library is credited, with a link', async () => {
  await show([book(1)])

  const credit = books()!.querySelector<HTMLElement>('.credit')!
  expect(credit.textContent).toBe('From Open Library')
  expect(within(credit).getByRole('link', { name: 'Open Library' }).getAttribute('href')).toBe('https://openlibrary.org')
})

/** A source of another name and address, as the API could name one later. */
const other = (number: number) => ({ name: 'Another Library', url: `https://library.test/works/${number}`, license: 'CC0-1.0', licenseUrl: null })

const credit = () => books()!.querySelector<HTMLElement>('.credit')!
const credited = () => within(credit()).queryAllByRole('link').map((one) => [one.textContent, one.getAttribute('href')])

test('books: the credit takes its name and address from the source of the books', async () => {
  await show([book(1, { source: other(1) })])

  expect(credit().textContent).toBe('From Another Library')
  expect(credited()).toEqual([['Another Library', 'https://library.test']])
})

test('books: each source is named once', async () => {
  await show([book(1), book(2, { source: other(2) }), book(3), book(4, { source: other(4) })])

  expect(credit().textContent).toBe('From Open Library, Another Library')
  expect(credited()).toEqual([
    ['Open Library', 'https://openlibrary.org'],
    ['Another Library', 'https://library.test'],
  ])
  expect(mixed(books()!)).toEqual([])
})

test.each(['javascript:alert(1)', 'http://['])('books: a source at %s is named without a link', async (url) => {
  await show([book(1, { source: { ...other(1), url } })])

  expect(credit().textContent).toBe('From Another Library')
  expect(credited()).toEqual([])
})

test('books: no part without books', async () => {
  await show([])

  expect(books()).toBe(null)
})

test('books come after Nearby and Connected, and Wikidata after them', async () => {
  await show([book(1)], { nearby: [neighbor(2)], connected: [link('genre', 'out', 3)] })

  expect(screen.getAllByRole('heading', { level: 2 }).map((one) => one.textContent).slice(-3)).toEqual(['Nearby', 'Connected', 'Books'])
  expect(books()!.nextElementSibling!.classList.contains('data')).toBe(true)
})

test('books: titles and authors are never read as HTML, and an address that is not of the web is no link', async () => {
  await show([book(1, { title: '<b>t</b>', authors: ['<b>a</b>'], source: { name: 'Open Library', url: 'javascript:alert(1)', license: 'CC0-1.0', licenseUrl: null } })])

  expect(books()!.querySelector('b')).toBe(null)
  expect(books()!.textContent).toContain('<b>t</b>')
  expect(within(books()!).queryByRole('link', { name: '<b>t</b>' })).toBe(null)
})
