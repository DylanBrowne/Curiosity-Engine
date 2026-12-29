import { afterEach, expect, test } from 'vitest'
import { measure } from './covers.ts'

afterEach(() => document.body.replaceChildren())

function at(element: Element, left: number, top: number, width: number, height: number) {
  element.getBoundingClientRect = () => new DOMRect(left, top, width, height)
  return element
}

/** A stage of 600 x 600 whose button for new places has its top here. */
function stage(buttonTop: number) {
  document.body.innerHTML = '<div id="stage"><div id="map"></div><div class="controls"><button></button></div></div>'
  const find = (selector: string) => document.querySelector(selector)!
  // The controls stand 20px above the foot, however many lines they have.
  at(find('.controls'), 20, buttonTop, 560, 580 - buttonTop)
  at(find('button'), 20, buttonTop, 130, 48)
  return measure(at(find('#map'), 0, 0, 600, 600), find('#stage')).covers
}

test('a message that lifts the button does not ask for more room', () => {
  // Alone at the foot, and lifted by a line that came below it.
  expect(stage(532).bottom).toBe(68)
  expect(stage(470).bottom).toBe(68)
})
