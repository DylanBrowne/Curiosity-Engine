// The map of a set: its markers, buttons and credit. It decides when the map moves by itself.
import { useEffect, useImperativeHandle, useLayoutEffect, useMemo, useRef, useState, type Ref } from 'react'
import { createPortal } from 'react-dom'
import type { PlaceCard } from '../api/client.ts'
import { around, contains, DOWNTOWN, outward, type Point, type Section } from '../geo.ts'
import type { PlaceSet, Size, View } from '../explore/sets.ts'
import { ExternalLink } from '../parts/ExternalLink.tsx'
import { Plate } from '../parts/Plate.tsx'
import { words } from '../words.ts'
import { createMap, type MapHandle, type PaddingOptions } from './create.ts'
import { covered } from './padding.ts'
import { Shore } from './Shore.tsx'
import { mapVariables } from './style.ts'
import './MapView.css'

const PHONE = '(max-width: 47.4375em)'
// Within this the screen has the same size: a scrollbar, or a name on two lines in the list, change no more.
const sameSize = (a: Size, b: Size) => Math.abs(a.width - b.width) <= 20 && Math.abs(a.height - b.height) <= 48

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

/** For a screen of another size: what the set was asked for again, or, once the reader moved the map, only the chosen one. */
function adapt(map: MapHandle, set: PlaceSet, moved: boolean) {
  // The part that was asked for. Without one, the whole region was, and the places say how far that is.
  if (!moved) return map.fit(set.section ?? boundsOf(set.places))
  const chosen = set.places.find((place) => place.qid === set.selected)
  if (chosen) reveal(map, chosen.location)
}

export type MapViewProps = {
  set: PlaceSet | null
  onSelect: (qid: string) => void
  onView: (view: View) => void
  handle: Ref<MapHandle | null>
  onMissing: () => void
  /** The map is there. */
  onReady: () => void
  /** Where the credit goes, so that it comes after the buttons for the keyboard. */
  creditPlace: HTMLElement | null
}

export default function MapView({ set, onSelect, onView, handle, onMissing, onReady, creditPlace }: MapViewProps) {
  const [map, setMap] = useState<MapHandle | null>(null)
  const [lying, setLying] = useState(() => window.matchMedia(PHONE).matches)
  const box = useRef<HTMLDivElement>(null)
  const padding = useRef<PaddingOptions>({ top: 0, bottom: 0, left: 0, right: 0 })
  // The set the map was made for, and the last one that was brought onto it.
  const made = useRef<string | null>(null)
  const shown = useRef<string | null>(null)
  const chosen = useRef<string | null>(null)
  // The screen the view was made for, and whether the reader has moved the map since the set came.
  const sized = useRef<{ size: Size; lying: boolean } | null>(null)
  const moved = useRef(false)
  const latest = useRef({ set, onView, onMissing, onReady })

  useLayoutEffect(() => {
    latest.current = { set, onView, onMissing, onReady }
  })

  const keep = (view: View) => latest.current.onView({ ...view, moved: moved.current })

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
    const stop = new AbortController()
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
      onView: (view) => {
        moved.current ||= view.moved === true
        keep(view)
      },
      onMoved: () => {
        moved.current = true
      },
      onFail: () => latest.current.onMissing(),
      signal: stop.signal,
    }).then((ready) => {
      if (stop.signal.aborted) return ready?.remove()
      if (!ready) return latest.current.onMissing()
      // The screen may have changed its size while the map loaded.
      ready.pad(padding.current, window.matchMedia(PHONE).matches)
      created = ready
      setMap(ready)
      latest.current.onReady()
    })
    return () => {
      stop.abort()
      created?.remove()
      own.remove()
      setMap(null)
    }
  }, [])

  // Leaving the screen is the last chance to keep a view that the reader has made and the map has not
  // reported yet, as after a drag that was let go beside it. A move of the app is not kept. A layout
  // effect, so that the map's box still has its size.
  useLayoutEffect(() => {
    if (!map) return
    return () => {
      if (!map.unreported()) return
      moved.current = true
      keep(map.view())
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps -- `keep` reads only refs.
  }, [map])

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

  // The map moves by itself for a new set only if it has to: see each case. A layout effect, so that
  // it sees the map before anyone hears that the new list made its box lower.
  useLayoutEffect(() => {
    if (!map || !set || shown.current === set.id) return
    const first = shown.current === null
    shown.current = set.id
    chosen.current = set.selected
    // A move that still runs ends here, before `moved` is set for the new set: ending a move of the
    // reader marks the map as moved, which must not carry over to this set. It counts for no set.
    map.stay()
    const { size } = map.view()
    sized.current = { size, lying: window.matchMedia(PHONE).matches }
    const kept = set.view
    const other = kept?.size !== undefined && !sameSize(kept.size, size)
    moved.current = kept?.moved ?? false
    // The map was made with this set in sight.
    if (first && made.current === set.id) {
      if (other) adapt(map, set, moved.current)
      if (other && moved.current) keep(map.view())
      if (!kept) keep(map.view())
    } else if (kept && !other) map.show(kept, false)
    else if (kept && moved.current) {
      // At once, so that what is covered can be told right away.
      map.show(kept, true)
      adapt(map, set, true)
      keep(map.view())
    } else if (kept) adapt(map, set, false)
    else if (first) map.fit(set.section ?? boundsOf(set.places))
    else if (!set.section) map.fit(boundsOf(set.places))
    else {
      // "New places" asked for what was in sight then. The map stays if that still shows every place,
      // compared as the API got it, rounded outward. Kept for going back.
      const seen = outward(map.section())
      if (set.places.every((place) => contains(seen, place.location))) keep(map.view())
      else map.fit(set.section)
    }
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
          padding.current = covered(lying, width, window.innerWidth, shore)
          if (!map) return
          map.pad(padding.current, lying)
          const { size } = map.view()
          const was = sized.current
          const now = latest.current.set
          if (!was || !now || (sameSize(was.size, size) && was.lying === lying)) return
          sized.current = { size, lying }
          // A drag just let go may still glide. It ends first, so that it counts.
          map.stay()
          adapt(map, now, moved.current)
          if (moved.current) keep(map.view())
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
      {creditPlace &&
        createPortal(
          <div className="map-credit" style={mapVariables}>
            <ExternalLink href="https://openfreemap.org">{words.map.credit.openFreeMap}</ExternalLink>
            <ExternalLink href="https://www.openmaptiles.org/">{words.map.credit.openMapTiles}</ExternalLink>
            <ExternalLink href="https://www.openstreetmap.org/copyright">{words.map.credit.osm}</ExternalLink>
          </div>,
          creditPlace,
        )}
    </>
  )
}
