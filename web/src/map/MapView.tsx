// The map of a set: its markers, buttons and credit. It decides when the map moves by itself.
import { useEffect, useImperativeHandle, useLayoutEffect, useMemo, useRef, useState, type Ref } from 'react'
import { createPortal } from 'react-dom'
import type { PlaceCard } from '../api/client.ts'
import { around, contains, DOWNTOWN, type Point, type Section } from '../geo.ts'
import type { PlaceSet, View } from '../explore/sets.ts'
import { ExternalLink } from '../parts/ExternalLink.tsx'
import { Plate } from '../parts/Plate.tsx'
import { words } from '../words.ts'
import { createMap, type MapHandle, type PaddingOptions } from './create.ts'
import { Shore, type Reach } from './Shore.tsx'
import { mapVariables } from './style.ts'
import './MapView.css'

const PHONE = '(max-width: 47.4375em)'
// Half a marker and a little air, so that one at the edge of the free part is clear of what covers.
const MARKER_ROOM = 22

/** What the shore, the buttons and the credit cover: the values of the picked look. */
function covered(lying: boolean, width: number, shore: Reach): PaddingOptions {
  if (lying) return { top: 46, bottom: Math.max(214, shore.foot + 82), left: 34, right: 74 }
  const wide = window.innerWidth > 1700
  const padding = {
    top: 86,
    bottom: window.innerWidth < 1430 ? 140 : 104,
    left: Math.max(wide ? 220 : 246, shore.widest + MARKER_ROOM),
    right: wide ? 180 : 134,
  }
  // On a small map these would leave hardly any of it. Then only what is really covered counts.
  if (width - padding.left - padding.right >= 320) return padding
  return { ...padding, left: shore.widest + MARKER_ROOM, right: 80 }
}

function boundsOf(places: PlaceCard[]): Section {
  const lats = places.map((place) => place.location.lat)
  const lons = places.map((place) => place.location.lon)
  return { west: Math.min(...lons), south: Math.min(...lats), east: Math.max(...lons), north: Math.max(...lats) }
}

/** Moves only if the point is under something or off the map, and keeps the zoom. */
function reveal(map: MapHandle, point: Point) {
  const free = map.section()
  if (contains(free, point)) return
  const lon = (free.east - free.west) / 2
  const lat = (free.north - free.south) / 2
  map.fit({ west: point.lon - lon, south: point.lat - lat, east: point.lon + lon, north: point.lat + lat })
}

export type MapViewProps = {
  set: PlaceSet | null
  onSelect: (qid: string) => void
  onView: (view: View) => void
  handle: Ref<MapHandle | null>
  onMissing: () => void
}

export default function MapView({ set, onSelect, onView, handle, onMissing }: MapViewProps) {
  const [map, setMap] = useState<MapHandle | null>(null)
  const [lying, setLying] = useState(() => window.matchMedia(PHONE).matches)
  const box = useRef<HTMLDivElement>(null)
  const padding = useRef<PaddingOptions>({ top: 0, bottom: 0, left: 0, right: 0 })
  // The set the map was made for, and the last one that was brought onto it.
  const made = useRef<string | null>(null)
  const shown = useRef<string | null>(null)
  const chosen = useRef<string | null>(null)
  const latest = useRef({ set, onView, onMissing })

  useLayoutEffect(() => {
    latest.current = { set, onView, onMissing }
  })

  useEffect(() => {
    const phone = window.matchMedia(PHONE)
    const follow = () => setLying(phone.matches)
    phone.addEventListener('change', follow)
    return () => phone.removeEventListener('change', follow)
  }, [])

  useEffect(() => {
    // A box of its own: removing a map also takes the classes off the box it was in.
    const own = document.createElement('div')
    own.className = 'map'
    box.current?.append(own)
    let left = false
    let created: MapHandle | null = null
    const first = latest.current.set
    made.current = first?.id ?? null
    shown.current = null
    void createMap(own, {
      section: first ? (first.section ?? boundsOf(first.places)) : around(DOWNTOWN),
      view: first?.view ?? null,
      label: words.map.label,
      cooperative: window.matchMedia(PHONE).matches,
      padding: padding.current,
      onView: (view) => latest.current.onView(view),
    }).then((ready) => {
      if (left) return ready?.remove()
      if (!ready) return latest.current.onMissing()
      // The screen may have changed its size while the map loaded.
      ready.pad(padding.current, window.matchMedia(PHONE).matches)
      created = ready
      setMap(ready)
    })
    return () => {
      left = true
      created?.remove()
      own.remove()
      setMap(null)
    }
  }, [])

  useImperativeHandle<MapHandle | null, MapHandle | null>(handle, () => map, [map])

  const elements = useMemo(
    () => new Map(set?.places.map((place) => [place.qid, document.createElement('div')])),
    // A set never changes its places.
    // eslint-disable-next-line react-hooks/exhaustive-deps
    [set?.id],
  )

  useEffect(() => {
    if (!map) return
    map.put(
      (set?.places ?? []).flatMap((place) => {
        const element = elements.get(place.qid)
        return element ? [{ point: place.location, element, above: place.qid === set?.selected }] : []
      }),
    )
  }, [map, elements, set?.places, set?.selected])

  // The map moves by itself for a new set only if it has to: see each case.
  useEffect(() => {
    if (!map || !set || shown.current === set.id) return
    const first = shown.current === null
    shown.current = set.id
    chosen.current = set.selected
    // The map was made with this set in sight.
    if (first && made.current === set.id) {
      if (!set.view) latest.current.onView(map.view())
    } else if (set.view) map.show(set.view)
    else if (first) map.fit(set.section ?? boundsOf(set.places))
    else if (!set.section) map.fit(boundsOf(set.places))
    // "New places" asked for what is in sight, so the map stays. Kept for going back.
    else latest.current.onView(map.view())
  }, [map, set])

  useEffect(() => {
    if (!map || !set || chosen.current === set.selected) return
    chosen.current = set.selected
    const place = set.places.find((one) => one.qid === set.selected)
    if (place) reveal(map, place.location)
  }, [map, set])

  return (
    <>
      <Shore
        lying={lying}
        onReach={(shore, width) => {
          padding.current = covered(lying, width, shore)
          map?.pad(padding.current, lying)
        }}
      >
        <div ref={box} className="map-ground" style={mapVariables} />
      </Shore>
      {set?.places.map((place, index) => {
        const element = elements.get(place.qid)
        if (!element) return null
        return createPortal(
          <button
            type="button"
            className="mark"
            aria-pressed={place.qid === set.selected}
            aria-label={words.map.mark(index + 1, place.label, !place.hook)}
            onClick={() => onSelect(place.qid)}
            // By keyboard one can reach a marker that is out of sight.
            onFocus={(event) => {
              if (map && event.currentTarget.matches(':focus-visible')) reveal(map, place.location)
            }}
          >
            <Plate number={index + 1} lesser={!place.hook} chosen={place.qid === set.selected} />
            <span className="tag" aria-hidden="true">
              {place.label}
            </span>
          </button>,
          element,
          `${set.id} ${place.qid}`,
        )
      })}
      {map && (
        <div className="zoom">
          {([1, -1] as const).map((by) => (
            <button key={by} type="button" aria-label={by > 0 ? words.map.zoomIn : words.map.zoomOut} onClick={() => map.zoom(by)}>
              <svg viewBox="0 0 20 20" width="20" height="20" aria-hidden="true">
                <path d={by > 0 ? 'M10 3v14M3 10h14' : 'M3 10h14'} stroke="currentColor" strokeWidth="1.8" fill="none" />
              </svg>
            </button>
          ))}
        </div>
      )}
      <div className="map-credit" style={mapVariables}>
        <ExternalLink href="https://openfreemap.org">{words.map.credit.openFreeMap}</ExternalLink>
        <ExternalLink href="https://www.openmaptiles.org/">{words.map.credit.openMapTiles}</ExternalLink>
        <ExternalLink href="https://www.openstreetmap.org/copyright">{words.map.credit.osm}</ExternalLink>
      </div>
    </>
  )
}
