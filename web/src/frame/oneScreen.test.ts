import { afterEach, beforeEach, expect, test } from 'vitest'
import { oneScreen } from './oneScreen.ts'

let clicks: string[]
let stop: () => void

beforeEach(() => {
  window.history.replaceState(null, '', '/items/Q1')
  document.body.innerHTML = '<a href="#x">Open</a>'
  clicks = []
  document.querySelector('a')!.addEventListener('click', (event) => clicks.push(event.defaultPrevented ? 'stopped' : 'taken'))
  stop = oneScreen()
})
afterEach(() => {
  stop()
  document.body.replaceChildren()
  window.history.replaceState(null, '', '/')
})

/** A click as the browser reports it: `detail` counts the clicks of a double click. */
const click = (detail: number) =>
  document.querySelector('a')!.dispatchEvent(new MouseEvent('click', { bubbles: true, cancelable: true, detail }))

test('a second click that lands on another screen does nothing', () => {
  click(1)
  window.history.pushState(null, '', '/')

  expect(click(2)).toBe(false)
  expect(click(3)).toBe(false)
  expect(clicks).toEqual(['taken'])
})

test('quick clicks on one screen count one by one', () => {
  click(1)
  click(2)
  click(3)

  expect(clicks).toEqual(['taken', 'taken', 'taken'])
})

test('a new first click starts over, and the keyboard is never held back', () => {
  click(1)
  window.history.pushState(null, '', '/')
  click(1)
  click(2)
  window.history.pushState(null, '', '/settings')
  click(0)

  expect(clicks).toEqual(['taken', 'taken', 'taken', 'taken'])
})
