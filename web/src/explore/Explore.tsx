import { Suspense, useEffect, useLayoutEffect, useReducer, useRef, useState } from 'react'
import { useLocation, useNavigate } from 'react-router'
import { announce } from '../frame/announce.ts'
import { Trouble } from '../frame/Trouble.tsx'
import { useHeading } from '../frame/useHeading.ts'
import { Wait } from '../frame/Wait.tsx'
import { around, DOWNTOWN, type Section } from '../geo.ts'
import type { MapHandle } from '../map/create.ts'
import { lazyMap } from '../map/lazyMap.ts'
import { MapBoundary } from '../map/MapBoundary.tsx'
import type { MapViewProps } from '../map/MapView.tsx'
import { ExternalLink } from '../parts/ExternalLink.tsx'
import { words } from '../words.ts'
import { nextSet } from './next.ts'
import { Panel } from './Panel.tsx'
import { PlaceList } from './PlaceList.tsx'
import { placeToShow } from './show.ts'
import { sets } from './sets.ts'
import './Explore.css'

const MapView = lazyMap<MapViewProps>(() => import('../map/MapView.tsx'))

// What became of the last request made from a step in the history.
// `by` is the button that was clicked, null if the screen asked by itself. `trouble` is what went wrong. It stays, with its button, while the next request is on its way.
type Button = 'new' | 'retry' | 'region'
type Status = { entry: string; section: Section | null; include: string | undefined; asking: boolean; by: Button | null; trouble: 'failed' | 'empty' | null }

/** The ID of the set that a step in the history shows, which a reload keeps. */
function setIn(state: unknown): string | null {
  if (typeof state !== 'object' || state === null || !('set' in state)) return null
  return typeof state.set === 'string' ? state.set : null
}

export function Explore() {
  const location = useLocation()
  const navigate = useNavigate()
  const [, redraw] = useReducer((count: number) => count + 1, 0)
  const [status, setStatus] = useState<Status | null>(null)
  const pending = useRef<{ entry: string; stop: AbortController } | null>(null)
  const mounted = useRef(false)
  // What had the focus when an answer came, and whether a place was chosen: both matter only
  // once the screen shows the result.
  const focused = useRef<Element | null>(null)
  const chosen = useRef(false)
  // Whether places are on the screen, for what is said if the map is missing.
  const listed = useRef(false)
  // The set that the step before showed, the one a click has just brought, and what on this screen
  // had the focus last: going back between sets has to tell what changed.
  const stepShowed = useRef<string | null>(null)
  const brought = useRef<string | null>(null)
  const lastFocus = useRef<Element | null>(null)
  const map = useRef<MapHandle>(null)
  const [missing, setMissing] = useState(false)
  const [mapReady, setMapReady] = useState(false)
  const [creditPlace, setCreditPlace] = useState<HTMLDivElement | null>(null)

  const id = setIn(location.state)
  const own = id === null ? null : sets.get(id)
  // A step that asks to show a place has no set yet, and another one must not pose as its answer.
  const toShow = placeToShow(location.state)
  const set = own ?? (toShow ? null : sets.lastShown())
  const place = set ? (set.places.find((one) => one.qid === set.selected) ?? null) : null
  const now = status?.entry === location.key ? status : null
  // Nor is what became of the requests of another step kept: one can come back to it.
  if (status && !now) setStatus(null)
  // Until then the heading has not got the place's name, which a screen reader should hear only once.
  const heading = useHeading(words.name, !toShow || now?.trouble != null)

  // Stable, as the stand-in for a map that did not load asks for.
  const [noMap] = useState(() => () => {
    setMissing(true)
    announce(listed.current ? words.map.missingWithList : words.map.missing)
  })
  const [onReady] = useState(() => () => setMapReady(true))

  function select(qid: string) {
    if (!set) return
    sets.select(set.id, qid)
    chosen.current = true
    redraw()
  }

  function ask(section: Section | null, by: Button | null, include?: string) {
    if (pending.current) return
    const mine = { entry: location.key, stop: new AbortController() }
    pending.current = mine
    const request = { entry: mine.entry, section, include }
    setStatus({ ...request, asking: true, by, trouble: now?.trouble ?? null })

    const answered = () => {
      pending.current = null
      focused.current = document.activeElement
    }
    const wentWrong = (trouble: 'failed' | 'empty') => {
      setStatus({ ...request, asking: false, by: null, trouble })
      announce(trouble === 'failed' ? words.trouble.notLoaded : words.places.none)
    }
    nextSet({ section, include }, mine.stop.signal).then(
      (next) => {
        if (pending.current !== mine) return
        answered()
        if (next === 'empty') return wentWrong('empty')
        // The status stays until the new step is there: a button that left before it would hand the
        // focus to a heading that does not have the place's name yet.
        announce(words.places.came(next.places.length, next.notice ? words.places[next.notice] : undefined))
        brought.current = next.id
        // A step of its own, unless this one showed no places yet. The button stays where it is.
        void navigate('/', { state: { set: next.id }, replace: !own, preventScrollReset: true })
      },
      () => {
        if (pending.current !== mine) return
        answered()
        wentWrong('failed')
      },
    )
  }

  useLayoutEffect(() => {
    listed.current = set !== null
    // A button that was taken away would leave the focus nowhere.
    if (focused.current && !focused.current.isConnected) heading.current?.focus()
    focused.current = null

    if (!chosen.current) return
    chosen.current = false
    const title = heading.current
    if (!title) return
    const { top, bottom } = title.getBoundingClientRect()
    // The phone's menu lies over the foot of the screen.
    const menu = parseFloat(getComputedStyle(document.documentElement).scrollPaddingBottom) || 0
    if (top >= 0 && bottom <= window.innerHeight - menu) return
    const behavior = document.documentElement.dataset.motion === 'less' ? 'auto' : 'smooth'
    title.scrollIntoView({ block: 'nearest', behavior })
  })

  // Back or forward brought another set: nothing else says so.
  function toldWhatChanged() {
    const before = stepShowed.current
    const byClick = brought.current
    stepShowed.current = set?.id ?? null
    brought.current = null
    if (!before || !place || set?.id === before || set?.id === byClick) return
    announce(words.places.chosenNow(place.label))
    const lost = lastFocus.current && !lastFocus.current.isConnected && document.activeElement === document.body
    if (lost) heading.current?.focus({ preventScroll: true })
  }

  useEffect(() => {
    toldWhatChanged()
    // An answer for another step in the history is no longer wanted.
    if (pending.current && pending.current.entry !== location.key) {
      pending.current.stop.abort()
      pending.current = null
    }
    if (own) return sets.see(own.id)
    if (toShow) return ask(around(toShow.at), null, toShow.qid)
    const last = sets.lastShown()
    if (last) void navigate('/', { state: { set: last.id }, replace: true, preventScrollReset: true })
    else ask(around(DOWNTOWN), null)
    // eslint-disable-next-line react-hooks/exhaustive-deps -- Only a step in the history starts something.
  }, [location.key])

  useEffect(() => {
    mounted.current = true
    return () => {
      mounted.current = false
      // Strict mode takes the screen away and puts it back at once. Only if it stays away is the
      // request given up, so that opening sends one request and not two.
      queueMicrotask(() => {
        if (mounted.current) return
        pending.current?.stop.abort()
        pending.current = null
      })
    }
  }, [])

  return (
    <div
      className={missing ? 'explore' : 'explore mapped'}
      onFocus={(event) => {
        lastFocus.current = event.target
      }}
    >
      <Panel heading={heading} place={place} notice={set?.notice ?? null} />

      <div className="stage">
        {missing ? (
          <p className="small">{set ? words.map.missingWithList : words.map.missing}</p>
        ) : (
          <MapBoundary onBroken={noMap}>
            <Suspense fallback={null}>
              <MapView
                set={set}
                opening={around(toShow?.at ?? DOWNTOWN)}
                handle={map}
                onSelect={select}
                onView={(view) => {
                  if (set) sets.look(set.id, view)
                }}
                onReady={onReady}
                onMissing={noMap}
                creditPlace={creditPlace}
              />
            </Suspense>
          </MapBoundary>
        )}
        {!missing && !mapReady && (
          <div className="map-wait">
            <Wait what={words.map.loading} />
          </div>
        )}
        <div className="controls">
          {set && (
            <button
              type="button"
              className="button"
              aria-busy={now?.by === 'new'}
              // With a map: what is in sight of it. Without one: the last part that was asked for.
              onClick={() => ask(map.current?.section() ?? set.section, 'new')}
            >
              {words.places.new}
            </button>
          )}
          {now?.asking && <Wait what={words.places.loading} />}
          {now?.trouble === 'failed' && <Trouble busy={now.by === 'retry'} onRetry={() => ask(now.section, 'retry', now.include)} />}
          {now?.trouble === 'empty' && (
            <div className="trouble">
              <p>{words.places.none}</p>
              <button type="button" className="button" aria-busy={now.by === 'region'} onClick={() => ask(null, 'region')}>
                {words.places.region}
              </button>
            </div>
          )}
        </div>
        {!missing && <div className="credit-place" ref={setCreditPlace} />}
      </div>

      {/* Its room is kept while there is no set yet, so that the map does not change its height. */}
      {!set && <div className="set" />}
      {set && (
        <section className="set" aria-label={words.places.all}>
          <PlaceList places={set.places} selected={set.selected} onSelect={select} />
          <p className="credit">
            <span>{words.places.data}</span>
            <ExternalLink href="https://www.wikidata.org/">{words.places.wikidata}</ExternalLink>
          </p>
        </section>
      )}
    </div>
  )
}
