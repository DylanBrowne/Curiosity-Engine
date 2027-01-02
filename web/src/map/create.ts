// The only file that knows MapLibre. It loads after the first screen.
import { Map as MapLibre, Marker, setWorkerUrl, type MapMouseEvent, type PaddingOptions, type StyleSpecification } from 'maplibre-gl'
import workerUrl from 'maplibre-gl/dist/maplibre-gl-worker.mjs?worker&url'
import 'maplibre-gl/dist/maplibre-gl.css'
import font from '@fontsource/national-park/files/national-park-latin-600-normal.woff2?url'
import type { Point, Section } from '../geo.ts'
import type { Size, View } from '../explore/sets.ts'
import { words } from '../words.ts'
import { free, onEarth } from './padding.ts'
import { DOTS, recolor, withDots, type Dot } from './style.ts'
import { mapTheme, onMapTheme } from './theme.ts'

export type { ExpressionSpecification, LayerSpecification, PaddingOptions, StyleSpecification } from 'maplibre-gl'

setWorkerUrl(workerUrl)

const STYLE = 'https://tiles.openfreemap.org/styles/bright'
const GIVE_UP_AFTER_MS = 10_000
const MAX_ZOOM = 15.5
// Far enough out that places from the whole region fit on a phone too.
const MIN_ZOOM = 5
// The app marks its own moves and its changes of size. Every other move is the reader's.
const APP = { app: true }
const SIZED = { sized: true }
// How far from the middle of a dot a click still counts, in px. A finger is less exact than a mouse.
const REACH = 12
const REACH_OF_FINGER = 22

export type MapHandle = {
  /** The markers on the map, in the order of the Tab key. One that is there already stays, with its focus. */
  put(marks: { point: Point; element: HTMLElement; above: boolean }[]): void
  /** The quiet dots, which take the place of those before. None if it is empty. */
  dots(dots: readonly Dot[]): void
  /** Brings the section into the part that nothing covers. */
  fit(section: Section): void
  /** Goes to a view that was kept, gliding there unless `jump`. */
  show(view: View, jump: boolean): void
  view(): View & { size: Size }
  /** Ends a move that is on its way where it is, and does not report it. */
  stay(): void
  /** Whether the reader has moved the map and its end has not been told yet. */
  unreported(): boolean
  /** The part of the map that nothing covers. */
  section(): Section
  zoom(by: 1 | -1): void
  /** For a new size of the screen. */
  pad(padding: PaddingOptions, cooperative: boolean): void
  remove(): void
}

const still = () => document.documentElement.dataset.motion === 'less'
const strong = () => document.documentElement.dataset.contrast === 'more'
/** Not every browser says what a click was made with. Then the device's usual pointer counts. */
const byFinger = (event: MouseEvent) =>
  'pointerType' in event && event.pointerType ? event.pointerType === 'touch' : window.matchMedia('(pointer: coarse)').matches
const bounds = (s: Section): [[number, number], [number, number]] => [[s.west, s.south], [s.east, s.north]]

/** The style, once the worker is there too: without it the map would stay empty and nobody would be told. */
async function loadStyle(signal: AbortSignal | undefined): Promise<StyleSpecification> {
  signal?.throwIfAborted()
  // One signal for both reasons to stop: the time is up, or nobody wants the map any more.
  const stop = new AbortController()
  const timer = setTimeout(() => stop.abort(), GIVE_UP_AFTER_MS)
  const cancel = () => stop.abort()
  signal?.addEventListener('abort', cancel)
  try {
    const load = async (address: string) => {
      const answer = await fetch(address, { signal: stop.signal })
      if (!answer.ok) throw new Error('not there')
      return answer
    }
    const [style] = await Promise.all([load(STYLE), load(workerUrl)])
    const read: StyleSpecification = await style.json()
    signal?.throwIfAborted()
    return read
  } finally {
    clearTimeout(timer)
    signal?.removeEventListener('abort', cancel)
  }
}

/** Null if there is no map: no WebGL2, no style in time, no worker, or stopped by `signal`. */
export async function createMap(
  box: HTMLElement,
  options: {
    section: Section
    view: View | null
    label: string
    cooperative: boolean
    padding: PaddingOptions
    /** Where the map has come to rest, after a move of the app or of the reader. */
    onView?(view: View): void
    /** The reader has moved the map, also if the app cut that move short. */
    onMoved?(): void
    /** A dot was clicked. */
    onDot?(qid: string): void
    /** The map that was made has to be given up: its data cannot be loaded at all. */
    onFail?(): void
    signal?: AbortSignal
  },
): Promise<MapHandle | null> {
  let padding = options.padding
  const covered = () => free(padding, box.clientWidth, box.clientHeight)

  let map: MapLibre
  let read: StyleSpecification
  let dots: readonly Dot[] = []
  const styled = () => {
    const theme = mapTheme()
    const style = recolor(read, font, theme, strong())
    return dots.length ? withDots(style, dots, theme) : style
  }
  try {
    read = await loadStyle(options.signal)
    const { view, section } = options
    map = new MapLibre({
      container: box,
      style: styled(),
      ...(view
        ? { center: [view.center.lon, view.center.lat], zoom: view.zoom }
        : { bounds: bounds(section), fitBoundsOptions: { padding: covered() } }),
      // The credit is our own, so that it never folds.
      attributionControl: false,
      // The app says when the size changed: what the library does by itself cannot be told from a move.
      trackResize: false,
      dragRotate: false,
      pitchWithRotate: false,
      touchPitch: false,
      renderWorldCopies: false,
      maxZoom: MAX_ZOOM,
      minZoom: MIN_ZOOM,
      cooperativeGestures: options.cooperative,
      reduceMotion: still(),
      fadeDuration: still() ? 0 : 200,
      locale: {
        'Map.Title': options.label,
        'CooperativeGesturesHandler.WindowsHelpText': words.map.gestures.windows,
        'CooperativeGesturesHandler.MacHelpText': words.map.gestures.mac,
        'CooperativeGesturesHandler.MobileHelpText': words.map.gestures.touch,
      },
    })
  } catch {
    return null
  }

  // Without a listener MapLibre writes each error to the console, with the address of a tile, which
  // tells where the reader is looking. One tile less is nothing to report.
  // Only the data as a whole matters, and only until it was there once. The dots are not of the map.
  let loaded = false
  map.on('sourcedata', (event) => {
    loaded ||= event.sourceDataType === 'metadata' && event.sourceId !== DOTS
  })
  map.on('error', (event) => {
    if (!loaded && 'sourceId' in event && event.sourceId !== DOTS && !('tile' in event)) options.onFail?.()
  })
  // The library changes only what differs, so the map keeps its view and the data it has. Before it has
  // taken in the first style it would begin anew instead, so a change that early waits.
  let taken = false
  let waiting = false
  const restyle = () => {
    waiting = !taken
    if (taken) map.setStyle(styled())
  }
  map.on('style.load', () => {
    taken = true
    if (waiting) restyle()
  })
  const stopFollowing = onMapTheme(restyle)
  const markers = new Map<HTMLElement, Marker>()

  /** Whether the pointer is on the name over a sign. A name lets it through to what lies below. */
  const onName = ({ clientX: x, clientY: y }: MouseEvent) =>
    [...markers.keys()].some((element) => {
      const name = element.querySelector('.tag')
      if (!name || getComputedStyle(name).opacity === '0') return false
      const { left, right, top, bottom } = name.getBoundingClientRect()
      return x >= left && x <= right && y >= top && y <= bottom
    })

  /** The dot nearest to where the pointer is, if it is near enough and no sign or name lies there. */
  const dotAt = ({ point, originalEvent }: MapMouseEvent): Dot | undefined => {
    // A sign is an element over the canvas, and the map hears of a click on it too.
    if (originalEvent.target !== map.getCanvas()) return undefined
    let nearest: Dot | undefined
    let reach = byFinger(originalEvent) ? REACH_OF_FINGER : REACH
    for (const dot of dots) {
      const { x, y } = map.project([dot.lon, dot.lat])
      const far = Math.hypot(x - point.x, y - point.y)
      if (far <= reach) [nearest, reach] = [dot, far]
    }
    return nearest && !onName(originalEvent) ? nearest : undefined
  }
  map.on('click', (event) => {
    const dot = dotAt(event)
    if (dot) options.onDot?.(dot.qid)
  })
  map.on('mousemove', (event) => {
    map.getCanvas().style.cursor = dotAt(event) ? 'pointer' : ''
  })

  map.touchZoomRotate.disableRotation()
  map.keyboard.disableRotation()

  const view = () => {
    const { lat, lng } = map.getCenter()
    const { clientWidth: width, clientHeight: height } = map.getContainer()
    return { center: { lat, lon: lng }, zoom: map.getZoom(), size: { width, height } }
  }
  // A move that is cut short ends right there, with a moveend of its own. When the app cuts it short,
  // that view must not be stored: the set shown by now is the one the map is about to go to. A move of
  // the reader that is cut short still counts as theirs.
  let ending = false
  // A drag that is let go beside the map ends only once the mouse is over the map again, and stop()
  // ends it without a moveend. So its moves are what tells of it.
  let unreported = false
  const stop = () => {
    ending = true
    map.stop()
    ending = false
    // A drag that was still held, or let go beside the map, ended just now without a word. It was the
    // reader's move all the same: without this, a new size of the window would take the map back.
    if (unreported) options.onMoved?.()
    unreported = false
  }
  map.on('move', (event) => {
    if (!('app' in event) && !('sized' in event)) unreported = true
  })
  map.on('moveend', (event) => {
    if ('sized' in event) return
    unreported = false
    const moved = !('app' in event)
    if (moved) options.onMoved?.()
    if (!ending) options.onView?.({ ...view(), moved })
  })

  // The reader's setting decides, not only the device's.
  const motion = (duration: number) => ({ duration: still() ? 0 : duration, essential: !still() })

  return {
    put(marks) {
      const kept = new Set(marks.map((mark) => mark.element))
      for (const [element, marker] of markers) {
        if (kept.has(element)) continue
        marker.remove()
        markers.delete(element)
      }
      for (const { point, element, above } of marks) {
        element.style.zIndex = above ? '3' : '1'
        if (markers.has(element)) continue
        markers.set(element, new Marker({ element }).setLngLat([point.lon, point.lat]).addTo(map))
      }
    },
    dots(next) {
      if (!next.length && !dots.length) return
      dots = next
      // The pointer may rest where a dot was.
      map.getCanvas().style.cursor = ''
      restyle()
    },
    fit(section) {
      stop()
      // The box may have changed its size just now.
      map.resize(SIZED)
      map.fitBounds(bounds(section), { padding: covered(), maxZoom: MAX_ZOOM, ...motion(500) }, APP)
    },
    show({ center, zoom }, jump) {
      stop()
      map.resize(SIZED)
      map.easeTo({ center: [center.lon, center.lat], zoom, ...motion(jump ? 0 : 500) }, APP)
    },
    view,
    stay: stop,
    unreported: () => unreported,
    section() {
      // The canvas has the size the map was last told, which `unproject` counts from. The box can have
      // another one already: a taller list makes it lower before anyone says so.
      const { clientWidth: width, clientHeight: height } = map.getCanvas()
      const { top, bottom, left, right } = free(padding, width, height)
      const southWest = map.unproject([left, height - bottom])
      const northEast = map.unproject([width - right, top])
      return onEarth({ west: southWest.lng, south: southWest.lat, east: northEast.lng, north: northEast.lat })
    },
    zoom: (by) => void map.easeTo({ zoom: map.getZoom() + by, ...motion(250) }),
    pad(next, cooperative) {
      padding = next
      map.resize(SIZED)
      if (cooperative) map.cooperativeGestures.enable()
      else map.cooperativeGestures.disable()
    },
    remove() {
      stopFollowing()
      map.remove()
    },
  }
}
