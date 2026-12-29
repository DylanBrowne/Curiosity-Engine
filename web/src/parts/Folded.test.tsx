import { act, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { useLayoutEffect } from 'react'
import { afterEach, expect, test, vi } from 'vitest'
import { Folded } from './Folded.tsx'

// jsdom lays out nothing, so the test says how high the text is and how much of it shows.
let full = 40
const shown = 40
function measures() {
  vi.spyOn(HTMLElement.prototype, 'scrollHeight', 'get').mockImplementation(() => full)
  vi.spyOn(HTMLElement.prototype, 'clientHeight', 'get').mockImplementation(() => shown)
}

afterEach(() => {
  vi.restoreAllMocks()
  full = shown
})

const button = () => screen.queryByRole('button')

test('a text that fits has no button', () => {
  measures()
  render(<Folded lines={2}><span>short</span></Folded>)

  expect(button()).toBe(null)
})

/** What a layout effect of a part after it sees, as the one that restores the scroll position does. */
function After({ see }: { see: (button: string | null) => void }) {
  useLayoutEffect(() => {
    see(button()?.textContent ?? null)
  })
  return null
}

test('a text that is cut has its button in the first commit, so that the page is at its height at once', () => {
  full = 80
  measures()
  const seen: (string | null)[] = []

  render(<><Folded lines={2}><span>long</span></Folded><After see={(one) => seen.push(one)} /></>)

  expect(seen[0]).toBe('Read more')
})

test('a text that is cut off unfolds and folds again', async () => {
  full = 80
  measures()
  render(<Folded lines={2}><span>long</span></Folded>)

  expect(button()!.textContent).toBe('Read more')
  expect(button()!.getAttribute('aria-expanded')).toBe('false')

  await userEvent.click(button()!)
  expect(button()!.textContent).toBe('Read less')
  expect(button()!.getAttribute('aria-expanded')).toBe('true')

  await userEvent.click(button()!)
  expect(button()!.textContent).toBe('Read more')
})

test('it looks again after a change of width', () => {
  const measureAgain: (() => void)[] = []
  vi.stubGlobal('ResizeObserver', class {
    constructor(callback: () => void) {
      measureAgain.push(callback)
    }
    observe() {}
    disconnect() {}
  })
  measures()
  render(<Folded lines={2}><span>text</span></Folded>)
  expect(button()).toBe(null)

  full = 80
  act(() => measureAgain.forEach((again) => again()))

  expect(button()).not.toBe(null)
})

/** Where the link and the box lie, in pixels from the top. */
function places(link: number, box: number) {
  vi.spyOn(HTMLElement.prototype, 'getBoundingClientRect').mockImplementation(function (this: HTMLElement) {
    return new DOMRect(0, 0, 100, this.tagName === 'A' ? link : box)
  })
}

test('who keeps what was unfolded hears of a click and of a link that unfolds', async () => {
  full = 80
  measures()
  places(80, shown)
  const told = vi.fn()
  render(<Folded lines={2} onToggle={told}><a href="https://example.org">license</a></Folded>)

  act(() => screen.getByRole('link').focus())
  await userEvent.click(button()!)

  expect(told.mock.calls).toEqual([[true], [false]])
})

test.each([
  // The browser brings the link into view by scrolling the box, before or after it says so.
  ['the box was scrolled to it', 30, 26, true],
  ['it lies below the box', 80, 0, true],
  ['it can be seen', 20, 0, false],
])('a link with the focus unfolds the text if it was cut off: %s', (_, bottom, scrolled, unfolds) => {
  full = 80
  measures()
  places(bottom, shown)
  vi.spyOn(HTMLElement.prototype, 'scrollTop', 'get').mockReturnValue(scrolled)
  render(<Folded lines={2}><a href="https://example.org">license</a></Folded>)

  act(() => screen.getByRole('link').focus())

  expect(button()!.getAttribute('aria-expanded')).toBe(String(unfolds))
})
