import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { go, openApp, page, standIn } from '../test-standin.ts'
import { pages } from './pages.ts'

beforeEach(() => pages.clear())
afterEach(() => {
  vi.restoreAllMocks()
})

const source = { name: 'Wikipedia', url: 'https://en.wikipedia.org/wiki/Hill', license: 'CC-BY-SA-4.0', licenseUrl: 'https://creativecommons.org/licenses/by-sa/4.0/' }
const about = () => screen.queryByRole('heading', { name: 'About' })?.closest('section') ?? null

async function show(text: string | null) {
  standIn(() => page(1, { summary: text === null ? null : { text, source } }))
  await openApp()
}

test('the text of Wikipedia keeps its paragraphs, is never read as HTML and has its credit', async () => {
  await show('A <b>bold</b> hill.\nIt has a second paragraph.')

  expect([...about()!.querySelectorAll('.fold p')].map((one) => one.textContent)).toEqual(['A <b>bold</b> hill.', 'It has a second paragraph.'])
  expect(about()!.querySelector('b')).toBe(null)
  expect(about()!.querySelector('.credit')!.textContent).toBe('From Wikipedia, CC BY-SA 4.0')
  const links = within(about()!)
  expect(links.getByRole('link', { name: 'Wikipedia' }).getAttribute('href')).toBe(source.url)
  expect(links.getByRole('link', { name: 'CC BY-SA 4.0' }).getAttribute('href')).toBe(source.licenseUrl)
})

test('longTextFolds: after 4 lines, with a button to read the rest', async () => {
  // jsdom lays out nothing, so the test says how high the text is and how much of it shows.
  vi.spyOn(HTMLElement.prototype, 'scrollHeight', 'get').mockReturnValue(200)
  vi.spyOn(HTMLElement.prototype, 'clientHeight', 'get').mockReturnValue(100)
  await show('A long text.')
  const button = within(about()!).getByRole('button', { name: 'Read more' })
  expect(about()!.querySelector<HTMLElement>('.fold')!.style.webkitLineClamp).toBe('4')
  expect(button.getAttribute('aria-expanded')).toBe('false')

  await userEvent.click(button)

  expect(button.textContent).toBe('Read less')
  expect(button.getAttribute('aria-expanded')).toBe('true')
})

test('longTextFolds: a short text has no button', async () => {
  await show('Short.')

  expect(within(about()!).queryByRole('button')).toBe(null)
})

test('without a text there is no part about it', async () => {
  await show(null)

  expect(about()).toBe(null)
})

test('a text that was unfolded is still unfolded after going back, so that the page has its height', async () => {
  vi.spyOn(HTMLElement.prototype, 'scrollHeight', 'get').mockReturnValue(200)
  vi.spyOn(HTMLElement.prototype, 'clientHeight', 'get').mockReturnValue(100)
  standIn((url) => page(url.pathname.endsWith('Q1') ? 1 : 2, { summary: { text: 'A long text.', source } }))
  const router = await openApp()
  await userEvent.click(within(about()!).getByRole('button', { name: 'Read more' }))

  await go(router, '/items/Q2')
  expect(within(about()!).getByRole('button').textContent).toBe('Read more')

  await go(router, -1)
  const button = within(about()!).getByRole('button', { name: 'Read less' })
  expect(about()!.querySelector('.fold')!.classList.contains('open')).toBe(true)

  await userEvent.click(button)
  await go(router, 1)
  await go(router, -1)
  expect(within(about()!).getByRole('button').textContent).toBe('Read more')
})
