import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { expect, test } from 'vitest'
import { version } from '../../package.json'
import { sets } from '../explore/sets.ts'
import { words } from '../words.ts'
import { answer, cards, mixed, openApp, standIn } from '../test-standin.ts'

const headings = (level: number) => screen.getAllByRole('heading', { level }).map((one) => one.textContent)
const link = (within_: HTMLElement, name: string) => within(within_).getByRole<HTMLAnchorElement>('link', { name })

/** The part of the list that the source with this name has. */
const source = (name: string) => screen.getByRole('heading', { level: 3, name }).closest('li')!

const sources = [
  ['Wikidata', 'https://www.wikidata.org/', 'CC0 1.0', 'https://creativecommons.org/publicdomain/zero/1.0/'],
  ['Wikipedia', 'https://en.wikipedia.org/', 'CC BY-SA 4.0', 'https://creativecommons.org/licenses/by-sa/4.0/'],
  ['Wikimedia Commons', 'https://commons.wikimedia.org/', 'Each picture has its own license', 'https://commons.wikimedia.org/wiki/Commons:Licensing'],
  ['MusicBrainz', 'https://musicbrainz.org/', 'CC0 1.0', 'https://musicbrainz.org/doc/About/Data_License'],
  ['Open Library', 'https://openlibrary.org/', 'Names no license for its data', 'https://openlibrary.org/developers/licensing'],
  ['OpenStreetMap', 'https://www.openstreetmap.org/copyright', 'Open Database License 1.0', 'https://opendatacommons.org/licenses/odbl/1-0/'],
  ['OpenFreeMap', 'https://openfreemap.org/', 'MIT', 'https://github.com/hyperknot/openfreemap/blob/main/LICENSE.md'],
  ['OpenMapTiles', 'https://www.openmaptiles.org/', 'CC BY 4.0', 'https://creativecommons.org/licenses/by/4.0/'],
  ['Terrain Tiles (USGS and others)', 'https://registry.opendata.aws/terrain-tiles/', 'Public domain', 'https://github.com/tilezen/joerd/blob/master/docs/attribution.md'],
  ['ambientCG', 'https://ambientcg.com/', 'CC0 1.0', 'https://docs.ambientcg.com/license/'],
  ['Mona Sans', 'https://github.com/github/mona-sans', 'SIL Open Font License 1.1', 'https://openfontlicense.org/'],
  ['National Park', 'https://github.com/benhoepner/National-Park', 'SIL Open Font License 1.1', 'https://openfontlicense.org/'],
] as const

test.each(sources)('%s has its name, what it is used for, its license and links', async (name, url, license, licenseUrl) => {
  await openApp('/about')
  const part = source(name)

  expect(link(part, name).getAttribute('href')).toBe(url)
  expect(link(part, license).getAttribute('href')).toBe(licenseUrl)
  expect(part.querySelector('p')?.textContent).toMatch(/\w+ \w+/)
})

test('the list holds these sources and no other', async () => {
  await openApp('/about')
  expect(headings(3)).toEqual(sources.map(([name]) => name))
})

test('the terrain data is credited in the words it asks for', async () => {
  await openApp('/about')
  const part = source('Terrain Tiles (USGS and others)')

  expect(within(part).getByText('United States 3DEP (formerly NED) and global GMTED2010 and SRTM terrain data courtesy of the U.S. Geological Survey')).toBeTruthy()
  expect(within(part).getByText('Global ETOPO1 terrain data U.S. National Oceanic and Atmospheric Administration')).toBeTruthy()
})

test('the version is that of package.json', async () => {
  await openApp('/about')

  expect(version).toBe('0.5.0')
  expect(screen.getByText('Version 0.5.0')).toBeTruthy()
})

test('what this is comes first, then the data of the reader, the sources and the contact', async () => {
  await openApp('/about')

  expect(headings(1)).toEqual(['About'])
  expect(headings(2)).toEqual(['What this is', 'Your data', 'Where it comes from', 'Contact and version'])
})

test('every line about the app, the data of the reader and the contact is on the page', async () => {
  await openApp('/about')
  const { what, data, contact } = words.about

  for (const line of [...what.lines, ...data.lines, contact.line]) expect(screen.getByText(line, { selector: 'p' })).toBeTruthy()
})

test('the contact and the way to the OpenStreetMap data lead to the project on GitHub', async () => {
  await openApp('/about')
  const hrefs = screen.getAllByRole('link', { name: 'The project on GitHub' }).map((one) => one.getAttribute('href'))

  expect(hrefs).toEqual(['https://github.com/DylanBrowne/Curiosity-Engine', 'https://github.com/DylanBrowne/Curiosity-Engine'])
  expect(within(source('OpenStreetMap')).getByRole('link', { name: 'The project on GitHub' })).toBeTruthy()
})

test('every link to another site opens safely, and no element holds text beside another', async () => {
  await openApp('/about')
  const outside = [...screen.getByRole('main').querySelectorAll('a')]

  expect(outside.length).toBeGreaterThan(sources.length * 2)
  for (const one of outside) {
    expect(one.getAttribute('href')).toMatch(/^https:\/\//)
    expect(one.getAttribute('target')).toBe('_blank')
    expect(one.getAttribute('rel')).toBe('noopener noreferrer')
  }
  expect(mixed(document.body)).toEqual([])
})

test('the menu leads here last, and the screen takes the title and the focus', async () => {
  sets.clear()
  standIn(() => answer(cards(1, 8)))
  await openApp('/')
  const menu = within(screen.getByRole('navigation', { name: 'Main' })).getAllByRole('link')
  expect(menu.map((one) => one.textContent)).toEqual(['Explore', 'Settings', 'About'])

  await userEvent.click(menu[2]!)

  expect(document.title).toBe('About, Curiosity Engine')
  expect(document.activeElement).toBe(screen.getByRole('heading', { level: 1, name: 'About' }))
  expect(menu[2]!.getAttribute('aria-current')).toBe('page')
})
