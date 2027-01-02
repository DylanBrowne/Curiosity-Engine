// The small map of a page: the place and the places nearby, with the numbers of the list. It is there
// to see where they are, so its signs are no buttons: the list says it all.
import { useEffect, useMemo, useRef, useState } from 'react'
import { createPortal } from 'react-dom'
import type { Neighbor } from '../api/client.ts'
import { around, type Point } from '../geo.ts'
import { PHONE } from '../parts/phone.ts'
import { Plate } from '../parts/Plate.tsx'
import { words } from '../words.ts'
import { boundsOf } from './bounds.ts'
import { coversIn, measure } from './covers.ts'
import { createMap, type MapHandle } from './create.ts'
import { MapCredit } from './MapCredit.tsx'
import { cleared } from './padding.ts'
import { mapVariables } from './style.ts'
import { useMapTheme } from './theme.ts'
import { ZoomButtons } from './ZoomButtons.tsx'
import './map.css'

// Room for the signs at the edges, the name over the place, and the zoom buttons and credit. The last
// two grow with the text of the reader, so they are measured.
function padding(ground: Element | null) {
  const narrow = window.matchMedia(PHONE).matches
  const look = { top: 72, bottom: 44, left: narrow ? 32 : 90, right: narrow ? 72 : 90 }
  if (!ground?.parentElement) return look
  const { covers, rem } = measure(ground, ground.parentElement)
  return cleared(look, covers, rem)
}

export type SmallMapProps = {
  place: { label: string; location: Point }
  near: Neighbor[]
  onMissing: () => void
  /** The map is there. */
  onReady: () => void
}

export default function SmallMap({ place, near, onMissing, onReady }: SmallMapProps) {
  const [map, setMap] = useState<MapHandle | null>(null)
  const theme = useMapTheme()
  const box = useRef<HTMLDivElement>(null)
  const moved = useRef(false)
  // A place alone would fill the map with one field or roof: it gets 2 km to each side.
  const section = useMemo(
    () => (near.length ? boundsOf([place.location, ...near.map((one) => one.location)]) : around(place.location, 2)),
    [place.location, near],
  )
  const latest = useRef({ place, section, onMissing, onReady })

  useEffect(() => {
    latest.current = { place, section, onMissing, onReady }
  })

  useEffect(() => {
    // A box of its own: removing a map also takes the classes off the box it was in.
    const own = document.createElement('div')
    own.className = 'map'
    box.current?.append(own)
    const stop = new AbortController()
    let created: MapHandle | null = null
    const give = () => latest.current.onMissing()
    void createMap(own, {
      section: latest.current.section,
      view: null,
      label: words.map.nearbyLabel(latest.current.place.label),
      // At every size: the page must scroll over the map.
      cooperative: true,
      padding: padding(box.current),
      onMoved: () => {
        moved.current = true
      },
      onFail: give,
      signal: stop.signal,
    }).then((ready) => {
      if (stop.signal.aborted) return ready?.remove()
      if (!ready) return give()
      created = ready
      setMap(ready)
      latest.current.onReady()
    }, give)
    return () => {
      stop.abort()
      created?.remove()
      own.remove()
      setMap(null)
    }
  }, [])

  const elements = useMemo(
    () => ({ place: document.createElement('div'), near: near.map(() => document.createElement('div')) }),
    [near],
  )

  // New places are all brought into sight, also if the reader had moved the map.
  useEffect(() => {
    if (!map) return
    map.put([
      ...near.flatMap((one, index) => {
        const element = elements.near[index]
        return element ? [{ point: one.location, element, above: false }] : []
      }),
      { point: place.location, element: elements.place, above: true },
    ])
    map.pad(padding(box.current), true)
    // A move that still runs ends here, before the map counts as not moved: ending a move of the
    // reader marks it as moved.
    map.stay()
    moved.current = false
    map.fit(section)
  }, [map, elements, near, place.location, section])

  useEffect(() => {
    const ground = box.current
    if (!map || !ground) return
    let { size } = map.view()
    let room = JSON.stringify(padding(ground))
    const sizes = new ResizeObserver(() => {
      const now = map.view().size
      const needed = padding(ground)
      // The map can keep its size while its credit gets another number of lines.
      if (now.width === size.width && now.height === size.height && JSON.stringify(needed) === room) return
      size = now
      room = JSON.stringify(needed)
      // A drag that was not told of yet counts too.
      moved.current ||= map.unreported()
      map.pad(needed, true)
      if (!moved.current) map.fit(latest.current.section)
    })
    sizes.observe(ground)
    if (ground.parentElement) coversIn(ground.parentElement).forEach((cover) => sizes.observe(cover))
    return () => sizes.disconnect()
  }, [map])

  return (
    <>
      <div ref={box} className="map-ground" style={mapVariables[theme]} />
      {near.map((one, index) => {
        const element = elements.near[index]
        return (
          element &&
          createPortal(
            <div className="mark" aria-hidden="true">
              <Plate number={index + 1} lesser={!one.hook} chosen={false} />
            </div>,
            element,
            one.item.qid,
          )
        )
      })}
      {createPortal(
        <div className="mark here" aria-hidden="true">
          <Plate lesser={false} chosen />
          <span className="tag">{place.label}</span>
        </div>,
        elements.place,
      )}
      {map && <ZoomButtons map={map} />}
      <MapCredit />
    </>
  )
}
