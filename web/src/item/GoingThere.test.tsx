import { screen, within } from '@testing-library/react'
import { beforeEach, expect, test } from 'vitest'
import type { Page, Visit } from '../api/client.ts'
import { openApp, page, standIn } from '../test-standin.ts'
import { pages } from './pages.ts'

beforeEach(() => pages.clear())

const address = { houseNumber: '911', street: 'Pine Street', unit: null, city: 'Seattle', state: 'WA', postcode: '98101' }
const entry = { name: '© OpenStreetMap contributors', url: 'https://www.openstreetmap.org/way/1', license: 'ODbL-1.0', licenseUrl: 'https://www.openstreetmap.org/copyright' }

const visit = (change: Partial<Visit> = {}): Visit => ({
  name: 'Hall',
  address,
  website: 'https://example.org/hall',
  wheelchair: 'yes',
  snapshotAt: '2026-12-25T21:21:35Z',
  source: entry,
  ...change,
})

const going = () => screen.queryByRole('heading', { name: 'Going there' })?.closest('section') ?? null
const facts = () => [...going()!.querySelectorAll('.facts > *')].map((one) => one.textContent)
const credit = () => going()!.querySelector('.credit')?.textContent ?? null

async function show(change: Partial<Page>) {
  standIn(() => page(1, change))
  await openApp()
}

test('goingThere: address, website, wheelchair access, the age of the data and the credit', async () => {
  await show({ visit: visit() })

  expect(facts()).toEqual(['911 Pine Street, Seattle, WA 98101', 'Website', 'Wheelchair accessible'])
  const links = within(going()!)
  expect(links.getByRole('link', { name: 'Website' }).getAttribute('href')).toBe('https://example.org/hall')
  expect(credit()).toBe('© OpenStreetMap contributors, the entry. Data of 25 December 2026')
  expect(links.getByRole('link', { name: '© OpenStreetMap contributors' }).getAttribute('href')).toBe('https://www.openstreetmap.org/copyright')
  expect(links.getByRole('link', { name: 'the entry' }).getAttribute('href')).toBe('https://www.openstreetmap.org/way/1')
})

test.each([
  ['no house number', { houseNumber: null }, 'Pine Street, Seattle, WA 98101'],
  ['no city', { city: null }, '911 Pine Street, WA 98101'],
  ['no state', { state: null }, '911 Pine Street, Seattle, 98101'],
  ['no postcode', { postcode: null }, '911 Pine Street, Seattle, WA'],
  ['only the street', { houseNumber: null, city: null, state: null, postcode: null }, 'Pine Street'],
  ['a numbered unit', { unit: '400' }, '911 Pine Street #400, Seattle, WA 98101'],
  ['a unit in words', { unit: 'Suite 400' }, '911 Pine Street Suite 400, Seattle, WA 98101'],
  ['a unit that only starts with a number', { unit: '3rd Floor' }, '911 Pine Street 3rd Floor, Seattle, WA 98101'],
  ['a number with a letter', { unit: '12B' }, '911 Pine Street #12B, Seattle, WA 98101'],
  ['a unit that is one letter', { unit: 'B' }, '911 Pine Street #B, Seattle, WA 98101'],
])('goingThere: an address with %s', async (_, change, line) => {
  await show({ visit: visit({ address: { ...address, ...change }, website: null, wheelchair: null }) })

  expect(facts()).toEqual([line])
})

test.each([
  ['yes', 'Wheelchair accessible'],
  ['limited', 'Limited wheelchair access'],
  ['no', 'Not wheelchair accessible'],
  ['designated', 'Made for wheelchair users'],
])('goingThere: wheelchair access "%s" in words', async (value, said) => {
  await show({ visit: visit({ address: null, website: null, wheelchair: value }) })

  expect(facts()).toEqual([said])
})

test('goingThere: nothing for what is not known', async () => {
  await show({ visit: visit({ address: null, website: null, wheelchair: 'perhaps', snapshotAt: null }) })

  expect(going()!.querySelector('.facts')).toBe(null)
  expect(credit()).toBe('© OpenStreetMap contributors, the entry')
})

test('goingThere: without an entry of OpenStreetMap there is the map and no credit of one', async () => {
  await show({ visit: null })

  expect(going()!.querySelector('.well')).not.toBe(null)
  expect(going()!.querySelector('.facts')).toBe(null)
  expect(credit()).toBe(null)
})

test('a website that is no address of the web is text', async () => {
  await show({ visit: visit({ website: 'javascript:alert(1)', address: null, wheelchair: null }) })

  expect(facts()).toEqual(['javascript:alert(1)'])
  expect(going()!.querySelector('.facts a')).toBe(null)
})

test('the date is that of UTC', async () => {
  await show({ visit: visit({ snapshotAt: '2026-12-25T23:30:00-05:00' }) })

  expect(credit()).toContain('Data of 26 December 2026')
})

test.each([
  ['a place that is not suggested', { suggested: false }],
  ['a topic', { kind: 'topic', location: null, suggested: false }],
])('goingThere: nothing of it for %s', async (_, change) => {
  await show({ visit: visit(), ...change })

  expect(going()).toBe(null)
  expect(document.querySelector('main')!.textContent).not.toContain('Pine Street')
  expect(screen.queryByRole('link', { name: 'Website' })).toBe(null)
})
