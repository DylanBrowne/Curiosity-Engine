import { afterEach, expect, test } from 'vitest'
import { coversIn, measure } from './covers.ts'

afterEach(() => document.body.replaceChildren())

function at(element: Element, left: number, top: number, width: number, height: number) {
  element.getBoundingClientRect = () => new DOMRect(left, top, width, height)
  return element
}

/** A stage of 600 x 600 whose button for new places has its top here. */
function stage(buttonTop: number) {
  document.body.innerHTML = '<div id="stage"><div id="map"></div><div class="controls"><div class="offers"><button></button></div></div></div>'
  const find = (selector: string) => document.querySelector(selector)!
  // The controls stand 20px above the foot, however many lines they have.
  at(find('.controls'), 20, buttonTop, 560, buttonTop < 400 ? 48 : 580 - buttonTop)
  at(find('.offers'), 20, buttonTop, 130, 48)
  at(find('button'), 20, buttonTop, 130, 48)
  return measure(at(find('#map'), 0, 0, 600, 600), find('#stage')).covers
}

test('a message that lifts the button does not ask for more room', () => {
  // Alone at the foot, and lifted by a line that came below it.
  expect(stage(532).bottom).toBe(68)
  expect(stage(470).bottom).toBe(68)
})

test('buttons in two rows ask for the room of both', () => {
  document.body.innerHTML = '<div id="stage"><div id="map"></div><div class="controls"><div class="offers"><button></button><button></button></div></div></div>'
  const find = (selector: string) => document.querySelector(selector)!
  at(find('.controls'), 20, 474, 320, 106)
  at(find('.offers'), 20, 474, 320, 106)
  at(find('button:first-child'), 20, 474, 180, 48)
  at(find('button:last-child'), 20, 532, 200, 48)

  expect(measure(at(find('#map'), 0, 0, 360, 600), find('#stage')).covers.bottom).toBe(126)
})

test('a switch at the top of the map asks for the room that it takes', () => {
  document.body.innerHTML = '<div id="stage" class="stage"><div id="map"></div><button class="all-places"></button><div class="controls"></div></div>'
  const find = (selector: string) => document.querySelector(selector)!
  at(find('.all-places'), 380, 20, 150, 42)

  expect(measure(at(find('#map'), 0, 0, 600, 600), find('#stage')).covers).toEqual({ top: 62, bottom: 0, right: 0 })
  expect(coversIn(find('#stage'))).toEqual([find('.all-places')])
})

test('the buttons count as covering the foot, also where a high shore lifts them into the upper half', () => {
  expect(stage(200).bottom).toBe(400)
  expect(stage(200).top).toBe(0)
})
