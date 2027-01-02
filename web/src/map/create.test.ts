// The real create.ts over a stand-in for MapLibre, which fires its events as the library does:
// resize() ends with moveend, and a new move first ends the one that runs.
import { beforeEach, expect, test, vi } from 'vitest'
import type { View } from '../explore/sets.ts'
import { createMap, type MapHandle } from './create.ts'
import { dotColors, mapColors } from './style.ts'

vi.unmock('./create.ts')

type Data = Record<string, unknown>

const library = vi.hoisted(() => {
  const maps: FakeMap[] = []
  class FakeMap {
    listeners = new Map<string, ((event: Record<string, unknown>) => void)[]>()
    gliding: Record<string, unknown> | null = null
    box: HTMLElement
    options: Record<string, unknown>
    center = { lat: 47.6, lng: -122.3 }
    zoom = 11
    corners = [{ lng: -122.4, lat: 47.5 }, { lng: -122.2, lat: 47.7 }]
    touchZoomRotate = { disableRotation() {} }
    keyboard = { disableRotation() {} }
    cooperativeGestures = { enable() {}, disable() {} }
    constructor(options: { container: HTMLElement }) {
      this.box = options.container
      this.options = options
      maps.push(this)
    }
    on(name: string, listener: (event: Record<string, unknown>) => void) {
      this.listeners.set(name, [...(this.listeners.get(name) ?? []), listener])
    }
    fire(name: string, data: Record<string, unknown> = {}) {
      this.listeners.get(name)?.forEach((listener) => listener({ type: name, ...data }))
    }
    stop() {
      const data = this.gliding
      this.gliding = null
      if (data) this.fire('moveend', data)
    }
    easeTo(to: { center?: [number, number]; zoom?: number }, data: Record<string, unknown> = {}) {
      this.stop()
      if (to.center) this.center = { lng: to.center[0], lat: to.center[1] }
      this.zoom = to.zoom ?? this.zoom
      this.gliding = data
    }
    fitBounds(_bounds: unknown, _options: unknown, data: Record<string, unknown> = {}) {
      this.easeTo({}, data)
    }
    resize(data: Record<string, unknown> = {}) {
      if (!this.gliding) this.fire('moveend', data)
    }
    drag() {
      this.stop()
      this.fire('moveend', { originalEvent: {} })
    }
    getCenter = () => this.center
    getZoom = () => this.zoom
    // The box can have another size than the map was last told. The canvas has that one, here with two
    // pixels for each one of the page.
    boxHeight = 600
    asked: [number, number][] = []
    getContainer = () => ({ clientWidth: 800, clientHeight: this.boxHeight })
    canvas = { clientWidth: 800, clientHeight: 600, width: 1600, height: 1200, style: { cursor: '' } }
    getCanvas = () => this.canvas
    // A thousandth of a degree is a pixel, counted from the corner at the top left.
    project = ([lon, lat]: [number, number]) => ({ x: (lon + 122.4) * 1000, y: (47.7 - lat) * 1000 })
    unproject = ([x, y]: [number, number]) => {
      this.asked.push([x, y])
      return x < 400 ? this.corners[0]! : this.corners[1]!
    }
    styles: unknown[] = []
    setStyle(style: unknown) {
      this.styles.push(style)
    }
    remove() {}
  }
  class FakeMarker {
    setLngLat = () => this
    addTo = () => this
    remove() {}
  }
  return { maps, FakeMap, FakeMarker }
})

vi.mock('maplibre-gl', () => ({ Map: library.FakeMap, Marker: library.FakeMarker, setWorkerUrl: () => undefined }))

const style = {
  version: 8,
  sources: { openmaptiles: { type: 'vector', url: 'x' } },
  layers: [{ id: 'water-name', type: 'symbol', source: 'openmaptiles', 'source-layer': 'water_name' }],
}
const answer = (ok: boolean) => Promise.resolve({ ok, json: () => Promise.resolve(style) })

beforeEach(() => {
  library.maps.length = 0
  document.documentElement.dataset.theme = 'light'
  vi.stubGlobal('fetch', () => answer(true))
})

const options = (onView: (view: View) => void = () => undefined, signal = new AbortController().signal) => ({
  onMoved: vi.fn<() => void>(),
  onFail: vi.fn<() => void>(),
  onDot: vi.fn<(qid: string) => void>(),
  section: { west: -122.4, south: 47.5, east: -122.2, north: 47.7 },
  view: null,
  label: 'Map',
  cooperative: false,
  padding: { top: 0, bottom: 0, left: 0, right: 0 },
  onView,
  signal,
})

/** `styled` is false for a map whose style the library has not taken in yet. */
async function open(styled = true) {
  const onView = vi.fn<(view: View) => void>()
  const given = options(onView)
  const handle = (await createMap(document.createElement('div'), given))!
  const map = library.maps[0]!
  if (styled) map.fire('style.load')
  return { handle, onView, onMoved: given.onMoved, onFail: given.onFail, onDot: given.onDot, map }
}

const at = (lat: number): View => ({ center: { lat, lon: -122.3 }, zoom: 12 })
const reported = (lat: number, zoom: number, moved: boolean) => ({ center: { lat, lon: -122.3 }, zoom, size: { width: 800, height: 600 }, moved })

test('the app sizes the map itself, and that never reaches onView', async () => {
  const { handle, onView, map } = await open()
  expect((map.options as Data).trackResize).toBe(false)

  handle.pad({ top: 1, bottom: 1, left: 1, right: 1 }, false)

  expect(onView).not.toHaveBeenCalled()
})

test('a view is reported when the map has arrived, not the one it left', async () => {
  const { handle, onView, map } = await open()

  handle.show(at(47.1), false)
  expect(onView).not.toHaveBeenCalled()
  map.stop()

  expect(onView.mock.calls).toEqual([[reported(47.1, 12, false)]])
})

test('a view on its way is not reported when another one takes over', async () => {
  const { handle, onView, map } = await open()

  handle.show(at(47.1), false)
  handle.show(at(47.2), false)
  handle.fit({ west: -122.4, south: 47.5, east: -122.2, north: 47.7 })
  map.stop()

  expect(onView.mock.calls).toEqual([[reported(47.2, 12, false)]])
})

test('a map told to stay reports nothing of the move it was on', async () => {
  const { handle, onView, map } = await open()

  handle.show(at(47.1), false)
  handle.stay()
  map.stop()

  expect(onView).not.toHaveBeenCalled()
})

test('a move of the reader is marked as theirs', async () => {
  const { handle, onView, map } = await open()

  map.drag()
  handle.zoom(1)
  map.stop()

  expect(onView.mock.calls).toEqual([[reported(47.6, 11, true)], [reported(47.6, 12, true)]])
})

test('the free part never leaves the earth', async () => {
  const { handle, map } = await open()
  map.corners = [{ lng: -190, lat: -95 }, { lng: 200, lat: 93 }]

  expect(handle.section()).toEqual({ west: -180, south: -90, east: 180, north: 90 })
})

test.each([['style', '/styles/'], ['worker', 'worker']])('no map without the %s', async (_, part) => {
  vi.stubGlobal('fetch', (address: string) => answer(!address.includes(part)))

  expect(await createMap(document.createElement('div'), options())).toBe(null)
  expect(library.maps).toHaveLength(0)
})

test('stopped while it loads, no map is built', async () => {
  const stop = new AbortController()
  let asked: AbortSignal | undefined
  vi.stubGlobal('fetch', (_address: string, init: { signal: AbortSignal }) => {
    asked = init.signal
    return answer(true)
  })

  const made = createMap(document.createElement('div'), options(undefined, stop.signal))
  stop.abort()

  expect(await made).toBe(null)
  expect(asked!.aborted).toBe(true)
  expect(library.maps).toHaveLength(0)
})

test('a flick of the reader that the app cuts short is not stored in the set to come', async () => {
  const { handle, onView, map } = await open()

  map.easeTo({}, { originalEvent: {} })
  handle.show(at(47.1), false)
  expect(onView).not.toHaveBeenCalled()
  map.stop()

  expect(onView.mock.calls).toEqual([[reported(47.1, 12, false)]])
})

test('a move that is not the app\'s is the reader\'s, such as one notch of the wheel', async () => {
  const { onView, onMoved, map } = await open()

  map.fire('moveend')

  expect(onView.mock.calls).toEqual([[reported(47.6, 11, true)]])
  expect(onMoved).toHaveBeenCalledTimes(1)
})

test('a move of the reader that the app cuts short still counts as one', async () => {
  const { handle, onView, onMoved, map } = await open()

  map.easeTo({}, { originalEvent: {} })
  handle.stay()

  expect(onMoved).toHaveBeenCalledTimes(1)
  expect(onView).not.toHaveBeenCalled()
})

test('a move of the app is none of the reader', async () => {
  const { handle, onMoved, map } = await open()

  handle.show(at(47.1), false)
  map.stop()
  handle.fit({ west: -122.4, south: 47.5, east: -122.2, north: 47.7 })
  handle.stay()

  expect(onMoved).not.toHaveBeenCalled()
})

const source = { sourceId: 'openmaptiles' }

test('map data that cannot be loaded at all means no map', async () => {
  const { onFail, map } = await open()

  map.fire('error', source)

  expect(onFail).toHaveBeenCalledTimes(1)
})

test.each([
  ['a single tile', { ...source, tile: {} }, false],
  ['an error that is not of the data', {}, false],
  ['the data, once it was there', source, true],
])('no reason to give the map up: %s', async (_, error, there) => {
  const { onFail, map } = await open()
  if (there) map.fire('sourcedata', { ...source, sourceDataType: 'metadata' })

  map.fire('error', error)

  expect(onFail).not.toHaveBeenCalled()
})

// The dots are data too, which is always there: it must not pass for that of the map.
test('dots that are there do not hide that the data of the map cannot be loaded', async () => {
  const { handle, onFail, map } = await open()
  handle.dots(DOTS)
  map.fire('sourcedata', { sourceId: 'dots', sourceDataType: 'metadata' })

  map.fire('error', source)

  expect(onFail).toHaveBeenCalledTimes(1)
})

test('dots that cannot be drawn are no reason to give the map up', async () => {
  const { handle, onFail, map } = await open()
  handle.dots(DOTS)

  map.fire('error', { sourceId: 'dots' })

  expect(onFail).not.toHaveBeenCalled()
})

test('the free part is measured on the map as it is drawn, not on a box that has just changed', async () => {
  const { handle, map } = await open()
  handle.pad({ top: 50, bottom: 100, left: 10, right: 20 }, false)
  map.boxHeight = 572

  handle.section()

  expect(map.asked).toEqual([[10, 500], [780, 50]])
})

// A drag that was let go beside the map: the library has moved, but says nothing of its end, not even
// when it is told to stop.
test('a move of the reader that has not ended is told, until it has', async () => {
  const { handle, map } = await open()
  expect(handle.unreported()).toBe(false)

  map.fire('move', { originalEvent: {} })
  expect(handle.unreported()).toBe(true)
  map.fire('moveend', { originalEvent: {} })
  expect(handle.unreported()).toBe(false)
})

test.each([
  ['a glide of the app', { app: true }],
  ['a new size', { sized: true }],
])('%s is no move of the reader', async (_, data) => {
  const { handle, map } = await open()

  map.fire('move', data)

  expect(handle.unreported()).toBe(false)
})

test('a new size in the middle of a drag does not end it', async () => {
  const { handle, map } = await open()
  map.fire('move', { originalEvent: {} })

  handle.pad({ top: 1, bottom: 1, left: 1, right: 1 }, false)

  expect(handle.unreported()).toBe(true)
})

test.each([
  ['a kept view', (handle: MapHandle) => handle.show(at(47.1), false)],
  ['a fit', (handle: MapHandle) => handle.fit({ west: -122.4, south: 47.5, east: -122.2, north: 47.7 })],
  ['being told to stay', (handle: MapHandle) => handle.stay()],
])('a held drag that %s ends is told as a move of the reader, once', async (_, end) => {
  const { handle, onView, onMoved, map } = await open()
  map.fire('move', { originalEvent: {} })

  end(handle)

  expect(onMoved).toHaveBeenCalledTimes(1)
  // There is no view to store here: the app may be about to go somewhere else.
  expect(onView).not.toHaveBeenCalled()
  expect(handle.unreported()).toBe(false)
  handle.stay()
  expect(onMoved).toHaveBeenCalledTimes(1)
})

test.each([
  ['normal', mapColors.light.waterText],
  ['more', mapColors.light.waterTextStrong],
])('a map made with %s contrast writes the names on the water in %s', async (contrast, color) => {
  document.documentElement.dataset.contrast = contrast

  const { map } = await open()
  delete document.documentElement.dataset.contrast

  const made = map.options.style as { layers: { paint: Record<string, unknown> }[] }
  expect(made.layers[0]!.paint['text-color']).toBe(color)
})

/** The color of the one layer, the names on the water, in a style the library got. */
const waterNames = (style: unknown) => (style as { layers: { paint: Record<string, unknown> }[] }).layers[0]!.paint['text-color']
// An observer hears of a change only after the code that made it.
const heard = () => new Promise((resolve) => setTimeout(resolve))

test('a map made in the dark theme is the dark one', async () => {
  document.documentElement.dataset.theme = 'dark'

  const { map } = await open()

  expect(waterNames(map.options.style)).toBe(mapColors.dark.waterText)
})

test('another theme while the map is there gives it the other colors, and it does not move', async () => {
  const { map, onView, onMoved } = await open()

  document.documentElement.dataset.theme = 'dark'
  await heard()
  expect(map.styles.map(waterNames)).toEqual([mapColors.dark.waterText])

  document.documentElement.dataset.theme = 'light'
  await heard()
  expect(map.styles.map(waterNames)).toEqual([mapColors.dark.waterText, mapColors.light.waterText])
  expect(onView).not.toHaveBeenCalled()
  expect(onMoved).not.toHaveBeenCalled()
  expect(library.maps).toHaveLength(1)
})

// The library would throw away what it has loaded so far, and write a warning to the console.
test('another theme before the style is taken in waits for that, and comes once', async () => {
  const { map } = await open(false)

  document.documentElement.dataset.theme = 'dark'
  await heard()
  expect(map.styles).toEqual([])

  map.fire('style.load')
  // The library says it again after each change.
  map.fire('style.load')
  expect(map.styles.map(waterNames)).toEqual([mapColors.dark.waterText])
})

test('the same theme set again changes nothing, and neither does any theme once the map is gone', async () => {
  const { handle, map } = await open()

  document.documentElement.dataset.theme = 'light'
  await heard()
  expect(map.styles).toEqual([])

  handle.remove()
  document.documentElement.dataset.theme = 'dark'
  await heard()
  expect(map.styles).toEqual([])
})

// At 100 and 120 px from the left and 100 px from the top.
const DOTS = [{ qid: 'Q1', lat: 47.6, lon: -122.3 }, { qid: 'Q2', lat: 47.6, lon: -122.28 }]
type Made = { layers: { id: string; paint: Record<string, unknown> }[] }
const dotLayer = (style: unknown) => (style as Made).layers.find((one) => one.id === 'dots')

test('dots come onto the map below its names, and go again', async () => {
  const { handle, map } = await open()
  expect(dotLayer(map.options.style)).toBeUndefined()

  handle.dots(DOTS)
  expect((map.styles[0] as Made).layers.map((one) => one.id)).toEqual(['dots', 'water-name'])

  handle.dots([])
  expect((map.styles[1] as Made).layers.map((one) => one.id)).toEqual(['water-name'])
})

test('a map that has no dots is not touched to take them away', async () => {
  const { handle, map } = await open()

  handle.dots([])

  expect(map.styles).toEqual([])
})

test('dots given before the style is taken in wait for it', async () => {
  const { handle, map } = await open(false)

  handle.dots(DOTS)
  expect(map.styles).toEqual([])
  map.fire('style.load')

  expect(map.styles.map((style) => dotLayer(style) !== undefined)).toEqual([true])
})

test('with another theme the dots stay, in the colors of the other map', async () => {
  const { handle, map } = await open()
  handle.dots(DOTS)
  expect(dotLayer(map.styles[0])?.paint['circle-color']).toBe(dotColors.light.fill)

  document.documentElement.dataset.theme = 'dark'
  await heard()

  expect(dotLayer(map.styles[1])?.paint['circle-color']).toBe(dotColors.dark.fill)
})

/** A click or a move of the pointer on the canvas, or on a sign that lies over it. */
const pointAt = (map: (typeof library.maps)[number], name: 'click' | 'mousemove', x: number, y: number, { by = 'mouse', onSign = false } = {}) =>
  map.fire(name, { point: { x, y }, originalEvent: { target: onSign ? {} : map.canvas, pointerType: by, clientX: x, clientY: y } })

test.each([
  ['on a dot', 100, 100, 'mouse', ['Q1']],
  ['between two, nearer to the second', 111, 100, 'mouse', ['Q2']],
  ['just beside one', 100, 112, 'mouse', ['Q1']],
  ['farther away', 100, 113, 'mouse', []],
  ['with a finger, which is less exact', 100, 122, 'touch', ['Q1']],
  ['with a finger, farther away', 100, 123, 'touch', []],
])('a click %s', async (_, x, y, by, opened) => {
  const { handle, map, onDot } = await open()
  handle.dots(DOTS)

  pointAt(map, 'click', x, y, { by })

  expect(onDot.mock.calls.flat()).toEqual(opened)
})

test('a browser that does not say what clicked is asked for its usual pointer', async () => {
  vi.stubGlobal('matchMedia', (query: string) => ({ matches: query === '(pointer: coarse)' }))
  const { handle, map, onDot } = await open()
  handle.dots(DOTS)

  map.fire('click', { point: { x: 100, y: 122 }, originalEvent: { target: map.canvas } })

  expect(onDot).toHaveBeenCalledWith('Q1')
})

test('a click on a sign over a dot is not one on the dot, nor is one where the dots were', async () => {
  const { handle, map, onDot } = await open()
  handle.dots(DOTS)
  pointAt(map, 'click', 100, 100, { onSign: true })

  handle.dots([])
  pointAt(map, 'click', 100, 100)

  expect(onDot).not.toHaveBeenCalled()
})

// The name over a sign lets the pointer through, so the canvas hears of a click on it.
test.each([
  ['that can be seen', '1', []],
  ['that is hidden', '0', ['Q1']],
])('a click on the name of a place %s, over a dot', async (_, opacity, opened) => {
  const { handle, map, onDot } = await open()
  handle.dots(DOTS)
  const element = document.createElement('div')
  element.innerHTML = `<button class="mark"></button><span class="tag" style="opacity: ${opacity}">Place 1</span>`
  element.querySelector('.tag')!.getBoundingClientRect = () => new DOMRect(60, 85, 80, 30)
  document.body.append(element)
  handle.put([{ point: { lat: 47.6, lon: -122.3 }, element, above: true }])

  pointAt(map, 'mousemove', 100, 100)
  expect(map.canvas.style.cursor).toBe(opened.length ? 'pointer' : '')
  pointAt(map, 'click', 100, 100)
  expect(onDot.mock.calls.flat()).toEqual(opened)
  element.remove()
})

test('the pointer says where a dot can be clicked, and no longer once the dots are gone', async () => {
  const { handle, map } = await open()
  handle.dots(DOTS)

  pointAt(map, 'mousemove', 100, 100)
  expect(map.canvas.style.cursor).toBe('pointer')
  pointAt(map, 'mousemove', 300, 300)
  expect(map.canvas.style.cursor).toBe('')

  pointAt(map, 'mousemove', 100, 100)
  handle.dots([])
  expect(map.canvas.style.cursor).toBe('')
})
