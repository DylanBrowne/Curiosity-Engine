// The map of a set: its markers, buttons and credit. It decides when the map moves by itself.
import { useEffect, useImperativeHandle, useLayoutEffect, useMemo, useRef, useState, type Ref } from 'react'
import { createPortal } from 'react-dom'
import { contains, outward, type Point, type Section } from '../geo.ts'
import { chosenIn, type PlaceSet, type Size, type View } from '../explore/sets.ts'
import { PHONE } from '../parts/phone.ts'
import { Plate } from '../parts/Plate.tsx'
import { words } from '../words.ts'
import { boundsOf } from './bounds.ts'
import { coversIn, measure } from './covers.ts'
import { createMap, type MapHandle, type PaddingOptions } from './create.ts'
import { MapCredit } from './MapCredit.tsx'
import { covered } from './padding.ts'
import { Shore, type Reach } from './Shore.tsx'
import { mapVariables, type Dot } from './style.ts'
import { useMapTheme } from './theme.ts'
import { ZoomButtons } from './ZoomButtons.tsx'
import './map.css'
import './MapView.css'

// Within this the screen has the same size: a scrollbar, or a name on two lines in the list, change no more.
const sameSize = (a: Size, b: Size) => Math.abs(a.width - b.width) <= 20 && Math.abs(a.height - b.height) <= 48

/**
 * Whether one finger, and a wheel without Ctrl, should scroll the page and not move the map: on a
 * phone, and wherever the map is as high as the window or higher, as on a phone held sideways: there
 * the page can hardly be grabbed beside it.
 */
const leavesThePage = (ground: Element | null) =>
  window.matchMedia(PHONE).matches || (ground?.clientHeight ?? 0) >= window.innerHeight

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
  if (!moved) {
    // The part that was asked for. Without one, the whole region was, and the places say how far that is.
    const { west, south, east, north } = set.section ?? boundsOf(set.places.map((place) => place.location))
    // The place of a dot can lie outside of it.
    const beside = set.beside ? [set.beside.location] : []
    return map.fit(boundsOf([{ lat: south, lon: west }, { lat: north, lon: east }, ...beside]))
  }
  const chosen = chosenIn(set)
  if (chosen) reveal(map, chosen.location)
}

export type MapViewProps = {
  set: PlaceSet | null
  /** Where the map opens if there is no set yet. */
  opening: Section
  onSelect: (qid: string) => void
  onView: (view: View) => void
  /** The places for the quiet dots, those of the set among them. Null for no dots. */
  dots: readonly Dot[] | null
  onDot: (qid: string) => void
  handle: Ref<MapHandle | null>
  onMissing: () => void
  /** The map is there. */
  onReady: () => void
  /** Where the credit goes, so that it comes after the buttons for the keyboard. */
  creditPlace: HTMLElement | null
}

export default function MapView({ set, opening, onSelect, onView, dots, onDot, handle, onMissing, onReady, creditPlace }: MapViewProps) {
  const [map, setMap] = useState<MapHandle | null>(null)
  const theme = useMapTheme()
  const [lying, setLying] = useState(() => window.matchMedia(PHONE).matches)
  const box = useRef<HTMLDivElement>(null)
  const padding = useRef<PaddingOptions>({ top: 0, bottom: 0, left: 0, right: 0 })
  // What the shore last told, with the width of the map then.
  const reach = useRef<{ shore: Reach; width: number; lying: boolean } | null>(null)
  // The set the map was made for, and the last one that was brought onto it.
  const made = useRef<string | null>(null)
  const shown = useRef<string | null>(null)
  const chosen = useRef<string | null>(null)
  // The screen the view was made for, and whether the reader has moved the map since the set came.
  const sized = useRef<{ size: Size; lying: boolean } | null>(null)
  const moved = useRef(false)
  const latest = useRef({ set, opening, onView, onDot, onMissing, onReady })

  useLayoutEffect(() => {
    latest.current = { set, opening, onView, onDot, onMissing, onReady }
  })

  const keep = (view: View) => latest.current.onView({ ...view, moved: moved.current })

  /** Measures anew what covers the map: whether the room it keeps free is another, or larger on a side. */
  function makeRoom(): { other: boolean; more: boolean } {
    const ground = box.current
    // The shore's parent holds the map and all that lies on it.
    const stage = ground?.closest('.map-paper')?.parentElement
    if (!ground || !stage || !reach.current) return { other: false, more: false }
    const { covers, rem } = measure(ground, stage)
    // On a phone the credit is at the top, and the zoom buttons start below it.
    stage.style.setProperty('--covered-top', `${covers.top}px`)
    const { shore, width, lying: atFoot } = reach.current
    const before = padding.current
    const next = covered(atFoot, width, window.innerWidth, shore, covers, rem)
    padding.current = next
    const sides = ['top', 'bottom', 'left', 'right'] as const
    return { other: sides.some((side) => next[side] !== before[side]), more: sides.some((side) => (next[side] ?? 0) > (before[side] ?? 0)) }
  }

  /** For another size of the screen, or another room that what lies on the map takes. */
  function follow(map: MapHandle) {
    // Less room to keep free hides nothing, so nothing moves for it, as when the offer of the location goes.
    const { more } = makeRoom()
    map.pad(padding.current, leavesThePage(box.current))
    const { size } = map.view()
    const was = sized.current
    const now = latest.current.set
    const atFoot = reach.current?.lying ?? false
    if (!was || !now || (!more && sameSize(was.size, size) && was.lying === atFoot)) return
    sized.current = { size, lying: atFoot }
    // A drag just let go may still glide. It ends first, so that it counts.
    map.stay()
    adapt(map, now, moved.current)
    if (moved.current) keep(map.view())
  }

  useEffect(() => {
    const phone = window.matchMedia(PHONE)
    const turned = () => setLying(phone.matches)
    phone.addEventListener('change', turned)
    return () => phone.removeEventListener('change', turned)
  }, [])

  // The window can get lower while the map keeps its size.
  useEffect(() => {
    if (!map) return
    const resized = () => map.pad(padding.current, leavesThePage(box.current))
    window.addEventListener('resize', resized)
    return () => window.removeEventListener('resize', resized)
  }, [map])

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
      section: first ? (first.section ?? boundsOf(first.places.map((place) => place.location))) : latest.current.opening,
      view: first?.view ?? null,
      label: words.map.label,
      cooperative: leavesThePage(box.current),
      padding: padding.current,
      onView: (view) => {
        moved.current ||= view.moved === true
        keep(view)
      },
      onMoved: () => {
        moved.current = true
      },
      onDot: (qid) => latest.current.onDot(qid),
      onFail: () => latest.current.onMissing(),
      signal: stop.signal,
    }).then((ready) => {
      if (stop.signal.aborted) return ready?.remove()
      if (!ready) return latest.current.onMissing()
      // The screen may have changed its size while the map loaded.
      makeRoom()
      ready.pad(padding.current, leavesThePage(box.current))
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

  // One of its own for each place of a dot, so that the signs of the others stay as they are.
  const besides = useMemo(
    () => document.createElement('div'),
    // eslint-disable-next-line react-hooks/exhaustive-deps
    [set?.id, set?.beside?.qid],
  )

  // The places with their numbers, and the one of a dot, which has none. Not for another view or choice.
  const places = set?.places
  const beside = set?.beside
  const signs = useMemo(() => {
    const numbered = (places ?? []).flatMap((place, index) => {
      const element = elements.get(place.qid)
      return element ? [{ place, element, number: index + 1 }] : []
    })
    return beside ? [...numbered, { place: beside, element: besides, number: null }] : numbered
  }, [places, beside, elements, besides])

  useEffect(() => {
    map?.put(signs.map(({ place, element }) => ({ point: place.location, element, above: place.qid === set?.selected })))
  }, [map, signs, set?.selected])

  // A place with a sign has no dot under it.
  useEffect(() => {
    if (!map) return
    const signed = new Set(signs.map(({ place }) => place.qid))
    map.dots((dots ?? []).filter((dot) => !signed.has(dot.qid)))
  }, [map, dots, signs])

  // The map moves by itself for a new set only if it has to: see each case. A layout effect, so that
  // it sees the map before anyone hears that the new list made its box lower.
  useLayoutEffect(() => {
    if (!map || !set || shown.current === set.id) return
    const first = shown.current === null
    shown.current = set.id
    chosen.current = set.selected
    // What lies on the map may be there only now, such as the buttons for places.
    const { other: otherRoom } = makeRoom()
    // Only then: this also takes the box's new size, which the comparison below must not see yet.
    if (otherRoom) map.pad(padding.current, leavesThePage(box.current))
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
      // A view that was kept stays, also if the room is another one.
      if (other || (otherRoom && !kept)) adapt(map, set, moved.current)
      if (other && moved.current) keep(map.view())
      if (!kept) keep(map.view())
    } else if (kept && !other) map.show(kept, false)
    else if (kept && moved.current) {
      // At once, so that what is covered can be told right away.
      map.show(kept, true)
      adapt(map, set, true)
      keep(map.view())
    } else if (kept) adapt(map, set, false)
    else if (first) map.fit(set.section ?? boundsOf(set.places.map((place) => place.location)))
    else if (!set.section) map.fit(boundsOf(set.places.map((place) => place.location)))
    // The reader asked to see what is around them: the map goes there.
    else if (set.around) map.fit(set.section)
    else {
      // "Search this area" asked for what was in sight then. The map stays if that still shows every place,
      // compared as the API got it, rounded outward. Kept for going back.
      const seen = outward(map.section())
      if (set.places.every((place) => contains(seen, place.location))) keep(map.view())
      else map.fit(set.section)
    }
  }, [map, set])

  // A credit can get another number of lines, and a button another height, while the map keeps its size.
  useEffect(() => {
    const stage = box.current?.closest('.map-paper')?.parentElement
    if (!map || !stage) return
    const sizes = new ResizeObserver(() => follow(map))
    coversIn(stage).forEach((cover) => sizes.observe(cover))
    return () => sizes.disconnect()
    // eslint-disable-next-line react-hooks/exhaustive-deps -- `follow` reads only refs.
  }, [map, set?.id, creditPlace])

  useEffect(() => {
    if (!map || !set || chosen.current === set.selected) return
    chosen.current = set.selected
    // Not for the place of a dot: the reader has just clicked it, so it is in sight.
    const place = set.places.find((one) => one.qid === set.selected)
    if (place) reveal(map, place.location)
  }, [map, set])

  return (
    <>
      <Shore
        lying={lying}
        onReach={(shore, width) => {
          reach.current = { shore, width, lying }
          if (map) follow(map)
          else makeRoom()
        }}
      >
        <div ref={box} className="map-ground" style={mapVariables[theme]} />
      </Shore>
      {set && signs.map(({ place, element, number }) =>
        createPortal(
          <>
            <button
              type="button"
              className="mark"
              aria-pressed={place.qid === set.selected}
              aria-label={words.map.mark(number, place.label, !place.hook)}
              onClick={() => onSelect(place.qid)}
              // By keyboard one can reach a marker that is out of sight.
              onFocus={(event) => {
                if (map && event.currentTarget.matches(':focus-visible')) reveal(map, place.location)
              }}
            >
              <Plate number={number ?? undefined} lesser={!place.hook} chosen={place.qid === set.selected} />
            </button>
            {/* Beside the button: inside, a checker reads it as one word with the number. */}
            <span className="tag" aria-hidden="true">
              {place.label}
            </span>
          </>,
          element,
          `${set.id} ${place.qid}`,
        ),
      )}
      {map && <ZoomButtons map={map} />}
      {creditPlace && createPortal(<MapCredit />, creditPlace)}
    </>
  )
}
