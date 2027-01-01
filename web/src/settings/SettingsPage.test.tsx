import { act, renderHook, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { locate, usePosition } from '../explore/locate.ts'
import { sets } from '../explore/sets.ts'
import { pages } from '../item/pages.ts'
import { locationStandIn } from '../test-standin-location.ts'
import { answer, cards, go, mixed, openApp, page, settle, standIn } from '../test-standin.ts'
import { settings } from './settings.ts'

beforeEach(() => {
  settings.reset()
  sets.clear()
  pages.clear()
})

afterEach(() => vi.restoreAllMocks())

const group = (name: string) => screen.getByRole('radiogroup', { name })
const names = (name: string) => within(group(name)).getAllByRole('radio').map((radio) => radio.parentElement?.textContent)
const radio = (name: string, choice: string) => within(group(name)).getByRole<HTMLInputElement>('radio', { name: choice })
const description = (name: string) => document.getElementById(group(name).getAttribute('aria-describedby') ?? '')?.textContent
const reset = () => screen.getByRole('button', { name: 'Reset all settings' })
const dialog = () => screen.queryByRole('dialog')
const inDialog = (name: string) => within(dialog()!).getByRole('button', { name })
const said = () => screen.getByRole('status').textContent

const rows = [
  ['Appearance', 'Light for the day, dark for the evening.', ['Dark', 'Light', 'Same as device']],
  ['Text size', 'Changes the words on every page.', ['Normal', 'Large', 'Larger']],
  ['High contrast', 'Stronger letters and lines.', ['On', 'Off', 'Same as device']],
  ['Less motion', 'The map jumps to a place instead of gliding there.', ['On', 'Off', 'Same as device']],
  ['Open directions in', 'Ask me shows the choice each time.', ['Ask me', 'Google', 'Apple', 'Waze']],
  ['Distances', 'As the crow flies, not by road.', ['Miles', 'Kilometers']],
  ['Open at my location', 'Your exact position stays in this browser. The map service sees which part of the map is loaded.', ['Always', 'When I ask', 'Never']],
] as const

test('each setting is a named group of choices with a line that explains it', async () => {
  await openApp('/settings')

  expect(screen.getAllByRole('radiogroup')).toHaveLength(rows.length)
  for (const [name, note, choices] of rows) {
    expect(names(name)).toEqual(choices)
    expect(description(name)).toBe(note)
  }
  expect(screen.getAllByRole('heading', { level: 2 }).map((one) => one.textContent)).toEqual(['Display', 'Going places'])
  expect(mixed(document.body)).toEqual([])
})

test.each([
  ['Appearance', 'Dark', 'appearance', 'dark'],
  ['Appearance', 'Light', 'appearance', 'light'],
  ['Appearance', 'Same as device', 'appearance', 'system'],
  ['Text size', 'Normal', 'text', 'normal'],
  ['Text size', 'Large', 'text', 'large'],
  ['Text size', 'Larger', 'text', 'larger'],
  ['High contrast', 'On', 'contrast', 'on'],
  ['High contrast', 'Off', 'contrast', 'off'],
  ['High contrast', 'Same as device', 'contrast', 'system'],
  ['Less motion', 'On', 'motion', 'less'],
  ['Less motion', 'Off', 'motion', 'full'],
  ['Less motion', 'Same as device', 'motion', 'system'],
  ['Open directions in', 'Ask me', 'directions', 'ask'],
  ['Open directions in', 'Google', 'directions', 'google'],
  ['Open directions in', 'Apple', 'directions', 'apple'],
  ['Open directions in', 'Waze', 'directions', 'waze'],
  ['Distances', 'Miles', 'distances', 'mi'],
  ['Distances', 'Kilometers', 'distances', 'km'],
] as const)('%s: %s is stored and shown as chosen', async (name, choice, key, value) => {
  // From another value, so that the click has something to change.
  const other = { appearance: value === 'dark' ? 'light' : 'dark', text: value === 'large' ? 'normal' : 'large', contrast: value === 'on' ? 'off' : 'on', motion: value === 'less' ? 'full' : 'less', directions: value === 'waze' ? 'google' : 'waze', distances: value === 'km' ? 'mi' : 'km' } as const
  settings.set({ [key]: other[key] })
  await openApp('/settings')
  expect(radio(name, choice).checked).toBe(false)

  await userEvent.click(radio(name, choice))

  expect(settings.get()[key]).toBe(value)
  expect(radio(name, choice).checked).toBe(true)
})

test('a setting that was changed elsewhere shows its value', async () => {
  settings.set({ directions: 'apple' })
  await openApp('/settings')
  expect(radio('Open directions in', 'Apple').checked).toBe(true)

  act(() => settings.set({ directions: 'ask' }))

  expect(radio('Open directions in', 'Ask me').checked).toBe(true)
})

test('a group is one stop for Tab, and the arrows choose within it', async () => {
  settings.set({ appearance: 'light', text: 'large' })
  await openApp('/settings')
  act(() => radio('Appearance', 'Light').focus())

  await userEvent.tab()
  expect(document.activeElement).toBe(radio('Text size', 'Large'))
  await userEvent.keyboard('{ArrowRight}')

  expect(settings.get().text).toBe('larger')
  expect(document.activeElement).toBe(radio('Text size', 'Larger'))
})

test('the menu leads to the screen, which takes the title and the focus', async () => {
  standIn(() => answer(cards(1, 8)))
  await openApp('/')

  await userEvent.click(screen.getByRole('link', { name: 'Settings' }))

  expect(document.title).toBe('Settings, Curiosity Engine')
  expect(document.activeElement).toBe(screen.getByRole('heading', { level: 1, name: 'Settings' }))
  expect(screen.getByRole('link', { name: 'Settings' }).getAttribute('aria-current')).toBe('page')
  expect(screen.getByRole('link', { name: 'Explore' }).getAttribute('aria-current')).toBeNull()
})

test('the menu marks Explore as the part a page of a place is in', async () => {
  standIn(() => page(1))
  const router = await openApp('/items/Q1')
  const explore = () => screen.getByRole('link', { name: 'Explore' }).getAttribute('aria-current')

  expect(explore()).toBe('true')

  await go(router, '/nothing/here')
  expect(explore()).toBeNull()
})

test('reset asks first, and Cancel changes nothing', async () => {
  settings.set({ appearance: 'light', distances: 'km' })
  const clearSets = vi.spyOn(sets, 'clear')
  const clearPages = vi.spyOn(pages, 'clear')
  await openApp('/settings')

  await userEvent.click(reset())
  expect(within(dialog()!).getByText('All settings go back to how they were at first, and the places start over.')).toBeTruthy()
  // A second press of Enter must not reset.
  expect(document.activeElement).toBe(inDialog('Cancel'))
  await userEvent.click(inDialog('Cancel'))

  expect(dialog()).toBeNull()
  expect(settings.get()).toMatchObject({ appearance: 'light', distances: 'km' })
  expect(clearSets).not.toHaveBeenCalled()
  expect(clearPages).not.toHaveBeenCalled()
  expect(document.activeElement).toBe(reset())
})

test('Escape closes the question and changes nothing', async () => {
  settings.set({ distances: 'km' })
  await openApp('/settings')
  await userEvent.click(reset())

  await userEvent.keyboard('{Escape}')

  expect(dialog()).toBeNull()
  expect(settings.get().distances).toBe('km')
  expect(document.activeElement).toBe(reset())
})

test('a yes puts all settings back, forgets places and pages, and says so', async () => {
  const first = settings.get()
  settings.set({ appearance: 'light', text: 'larger', directions: 'waze' })
  const clearSets = vi.spyOn(sets, 'clear')
  const clearPages = vi.spyOn(pages, 'clear')
  await openApp('/settings')
  await userEvent.click(reset())

  await userEvent.click(inDialog('Reset all settings'))

  expect(dialog()).toBeNull()
  expect(settings.get()).toEqual(first)
  expect(radio('Text size', 'Normal').checked).toBe(true)
  expect(clearSets).toHaveBeenCalled()
  expect(clearPages).toHaveBeenCalled()
  expect(document.activeElement).toBe(reset())
  expect(said()).toContain('Settings reset. The places start over.')
})

test('after a yes, going back to Explore asks once and shows new places', async () => {
  const calls = standIn((_url, number) => answer(cards(number * 10 + 1, 8)))
  const router = await openApp('/')
  await go(router, '/settings')
  await userEvent.click(reset())
  await userEvent.click(inDialog('Reset all settings'))

  await go(router, -1)

  expect(calls).toHaveLength(2)
  expect(calls[1]!.url.searchParams.get('exclude')).toBeNull()
  expect(screen.getByRole('heading', { level: 1 }).textContent).toBe('Place 11')
})

test('after a yes, going back to a page that was held asks for it again', async () => {
  const calls = standIn(() => page(1))
  const router = await openApp('/items/Q1')
  await go(router, '/settings')
  await userEvent.click(reset())
  await userEvent.click(inDialog('Reset all settings'))

  await go(router, -1)

  expect(calls).toHaveLength(2)
  expect(screen.getByRole('heading', { level: 1 }).textContent).toBe('Place 1')
})

const location = 'Open at my location'
const notYet = 'This works once your browser allows it. It asks after a click on “See what’s around you” on the map.'

test('"Open at my location" is the first row of "Going places" and asks the browser nothing', async () => {
  const browser = locationStandIn('prompt')
  await openApp('/settings')

  expect(names(location)).toEqual(['Always', 'When I ask', 'Never'])
  expect(description(location)).toBe('Your exact position stays in this browser. The map service sees which part of the map is loaded.')
  const going = screen.getByRole('heading', { name: 'Going places' }).parentElement!
  expect(within(going).getAllByRole('radiogroup')[0]).toBe(group(location))
  expect(radio(location, 'When I ask').checked).toBe(true)
  expect(screen.queryByText(notYet, { selector: 'p' })).toBeNull()

  await userEvent.click(radio(location, 'Always'))

  expect(settings.get().location).toBe('always')
  expect(screen.getByText(notYet, { selector: 'p' })).toBeTruthy()
  expect(said()).toContain(notYet)
  expect(browser.asked).toHaveLength(0)
  await userEvent.click(radio(location, 'Never'))
  expect(screen.queryByText(notYet, { selector: 'p' })).toBeNull()
  expect(mixed(document.body)).toEqual([])
})

test('with a granted permission "Always" needs no further word', async () => {
  locationStandIn('granted')
  settings.set({ location: 'always' })

  await openApp('/settings')

  expect(screen.queryByText(notYet, { selector: 'p' })).toBeNull()
})

test('a reset forgets the position', async () => {
  const browser = locationStandIn('granted')
  void locate(10_000)
  await settle()
  await browser.come(47.65, -122.35)
  const position = renderHook(() => usePosition()).result
  expect(position.current).not.toBeNull()
  await openApp('/settings')

  await userEvent.click(reset())
  await userEvent.click(inDialog('Reset all settings'))

  expect(position.current).toBeNull()
})

const denied = 'This app may not use your location. You can allow it in your browser’s settings for this site'
const sentence = (text: string) => screen.queryByText(text, { selector: 'p' })

test.each([
  ['prompt', notYet],
  ['unknown', notYet],
  ['denied', denied],
  ['granted', null],
] as const)('"Always" with a permission that is %s says what is true', async (permission, says) => {
  locationStandIn(permission)
  await openApp('/settings')

  await userEvent.click(radio(location, 'Always'))

  for (const text of [notYet, denied]) expect(sentence(text) !== null).toBe(text === says)
  if (says) expect(said()).toContain(says)
})

test('the sentence below "Always" follows the permission', async () => {
  const browser = locationStandIn('prompt')
  settings.set({ location: 'always' })
  await openApp('/settings')
  expect(sentence(notYet)).not.toBeNull()

  await browser.change('denied')
  expect(sentence(denied)).not.toBeNull()
  expect(sentence(notYet)).toBeNull()
  await browser.change('granted')
  expect(sentence(denied)).toBeNull()
  expect(sentence(notYet)).toBeNull()
})

test.each([
  ['appearance', 'Appearance', 'Same as device'],
  ['text', 'Text size', 'Normal'],
  ['contrast', 'High contrast', 'Same as device'],
  ['motion', 'Less motion', 'Same as device'],
  ['location', 'Open at my location', 'When I ask'],
  ['directions', 'Open directions in', 'Ask me'],
  ['distances', 'Distances', 'Miles'],
] as const)('a click on the choice of "%s" that is marked already counts as choosing it', async (key, name, choice) => {
  await openApp('/settings')
  const marked = within(group(name)).getByRole<HTMLInputElement>('radio', { checked: true })
  expect(marked.parentElement!.textContent).toBe(choice)
  expect(settings.chose(key)).toBe(false)

  await userEvent.click(radio(name, choice))

  expect(settings.chose(key)).toBe(true)
})
