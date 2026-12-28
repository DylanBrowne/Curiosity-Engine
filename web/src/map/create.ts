// The only file that knows MapLibre. It loads after the first screen.
import { Map as MapLibre, Marker, setWorkerUrl, type PaddingOptions, type StyleSpecification } from 'maplibre-gl'
import workerUrl from 'maplibre-gl/dist/maplibre-gl-worker.mjs?worker&url'
import 'maplibre-gl/dist/maplibre-gl.css'
import font from '@fontsource/national-park/files/national-park-latin-600-normal.woff2?url'
import type { Point, Section } from '../geo.ts'
import type { View } from '../explore/sets.ts'
import { words } from '../words.ts'
import { recolor } from './style.ts'

export type { LayerSpecification, PaddingOptions, StyleSpecification } from 'maplibre-gl'

setWorkerUrl(workerUrl)

const STYLE = 'https://tiles.openfreemap.org/styles/bright'
const GIVE_UP_AFTER_MS = 10_000
const MAX_ZOOM = 15.5
// Far enough out that places from the whole region fit on a phone too.
const MIN_ZOOM = 5
// Of the map, this much stays free however large the covered sides are.
const ALWAYS_FREE = 80

export type MapHandle = {
  /** The markers on the map, in the order of the Tab key. One that is there already stays, with its focus. */
  put(marks: { point: Point; element: HTMLElement; above: boolean }[]): void
  /** Brings the section into the part that nothing covers. */
  fit(section: Section): void
  /** Goes to a view that was kept. */
  show(view: View): void
  view(): View
  /** The part of the map that nothing covers. */
  section(): Section
  zoom(by: 1 | -1): void
  /** For a new size of the screen. */
  pad(padding: PaddingOptions, cooperative: boolean): void
  remove(): void
}

const still = () => document.documentElement.dataset.motion === 'less'
const within = (value: number, limit: number) => Math.min(Math.max(value, -limit), limit)
const bounds = (s: Section): [[number, number], [number, number]] => [[s.west, s.south], [s.east, s.north]]

/** Two opposite sides of the padding, made smaller if the box has no room for them. */
function room(first: number, second: number, size: number): [number, number] {
  const most = Math.max(0, size - ALWAYS_FREE)
  const share = first + second > most ? most / (first + second) : 1
  return [first * share, second * share]
}

/** Null if there is no map: no WebGL2, no style in time, or its worker cannot be loaded. */
export async function createMap(
  box: HTMLElement,
  options: {
    section: Section
    view: View | null
    label: string
    cooperative: boolean
    padding: PaddingOptions
    onView?(view: View): void
  },
): Promise<MapHandle | null> {
  let padding = options.padding
  const covered = () => {
    const [left, right] = room(padding.left ?? 0, padding.right ?? 0, box.clientWidth)
    const [above, below] = room(padding.top ?? 0, padding.bottom ?? 0, box.clientHeight)
    return { top: above, bottom: below, left, right }
  }

  let map: MapLibre
  try {
    const signal = AbortSignal.timeout(GIVE_UP_AFTER_MS)
    const load = async (address: string) => {
      const answer = await fetch(address, { signal })
      if (!answer.ok) throw new Error('not there')
      return answer
    }
    // The worker too: without it the map would stay empty and nobody would be told.
    const [style] = await Promise.all([load(STYLE), load(workerUrl)])
    const read: StyleSpecification = await style.json()
    const { view, section } = options
    map = new MapLibre({
      container: box,
      style: recolor(read, font),
      ...(view
        ? { center: [view.center.lon, view.center.lat], zoom: view.zoom }
        : { bounds: bounds(section), fitBoundsOptions: { padding: covered() } }),
      // The credit is our own, so that it never folds.
      attributionControl: false,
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
  map.on('error', () => undefined)
  map.touchZoomRotate.disableRotation()
  map.keyboard.disableRotation()

  const view = (): View => {
    const { lat, lng } = map.getCenter()
    return { center: { lat, lon: lng }, zoom: map.getZoom() }
  }
  map.on('moveend', () => options.onView?.(view()))

  // The reader's setting decides, not only the device's.
  const motion = (duration: number) => ({ duration: still() ? 0 : duration, essential: !still() })
  const markers = new Map<HTMLElement, Marker>()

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
    fit(section) {
      // The box may have changed its height just now, before MapLibre has noticed.
      map.resize()
      map.fitBounds(bounds(section), { padding: covered(), maxZoom: MAX_ZOOM, ...motion(500) })
    },
    show({ center, zoom }) {
      map.resize()
      map.easeTo({ center: [center.lon, center.lat], zoom, ...motion(500) })
    },
    view,
    section() {
      const { clientWidth: width, clientHeight: height } = map.getContainer()
      const { top, bottom, left, right } = covered()
      const southWest = map.unproject([left, height - bottom])
      const northEast = map.unproject([width - right, top])
      return {
        west: within(southWest.lng, 180),
        south: within(southWest.lat, 90),
        east: within(northEast.lng, 180),
        north: within(northEast.lat, 90),
      }
    },
    zoom: (by) => void map.easeTo({ zoom: map.getZoom() + by, ...motion(250) }),
    pad(next, cooperative) {
      padding = next
      if (cooperative) map.cooperativeGestures.enable()
      else map.cooperativeGestures.disable()
    },
    remove: () => map.remove(),
  }
}
