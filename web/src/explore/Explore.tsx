import { useEffect, useLayoutEffect, useReducer, useRef, useState } from 'react'
import { useLocation, useNavigate } from 'react-router'
import { announce } from '../frame/announce.ts'
import { useHeading } from '../frame/useHeading.ts'
import { Wait } from '../frame/Wait.tsx'
import { around, DOWNTOWN } from '../geo.ts'
import type { MapHandle } from '../map/create.ts'
import { lazyMap } from '../map/lazyMap.ts'
import { MapBoundary } from '../map/MapBoundary.tsx'
import type { MapViewProps } from '../map/MapView.tsx'
import { ExternalLink } from '../parts/ExternalLink.tsx'
import { PHONE } from '../parts/phone.ts'
import { useMediaQuery } from '../parts/useMediaQuery.ts'
import { settings, useSettings } from '../settings/settings.ts'
import { words } from '../words.ts'
import { AllPlaces } from './AllPlaces.tsx'
import { useDots } from './dots.ts'
import { usePermission, usePosition } from './locate.ts'
import { Messages } from './Messages.tsx'
import { Panel } from './Panel.tsx'
import { PlaceList } from './PlaceList.tsx'
import { placeToShow } from './show.ts'
import { chosenIn, sets, type PlaceSet } from './sets.ts'
import { useAsking, type Request } from './useAsking.ts'
import { useKeptFocus } from './useKeptFocus.ts'
import { usePreview } from './usePreview.ts'
import './Explore.css'

const MapView = lazyMap<MapViewProps>(() => import('../map/MapView.tsx'))

/** The ID of the set that a step in the history shows, which a reload keeps. */
function setIn(state: unknown): string | null {
  if (typeof state !== 'object' || state === null || !('set' in state)) return null
  return typeof state.set === 'string' ? state.set : null
}

export function Explore() {
  const location = useLocation()
  const navigate = useNavigate()
  const [, redraw] = useReducer((count: number) => count + 1, 0)
  // Whether a place was chosen: it matters only once the screen shows it.
  const chosen = useRef(false)
  // Whether places are on the screen, for what is said if the map is missing.
  const listed = useRef(false)
  // The set that the step before showed, and the one a click has just brought: going back between
  // sets has to tell what changed.
  const stepShowed = useRef<string | null>(null)
  const brought = useRef<string | null>(null)
  const map = useRef<MapHandle>(null)
  const [missing, setMissing] = useState(false)
  const [mapReady, setMapReady] = useState(false)
  const [creditPlace, setCreditPlace] = useState<HTMLDivElement | null>(null)
  const narrow = useMediaQuery(PHONE)
  // On a phone with the map, no sentence stands on the map, and neither does the switch for the dots.
  const below = narrow && !missing
  const { answerCame, onScreen } = useKeptFocus(below)
  const dots = useDots(!missing)
  const preview = usePreview(() => {
    chosen.current = true
    redraw()
  })

  const id = setIn(location.state)
  const own = id === null ? null : sets.get(id)
  // A step that asks to show a place has no set yet, and another one must not pose as its answer.
  const toShow = placeToShow(location.state)
  const set = own ?? (toShow ? null : sets.lastShown())
  const place = set && chosenIn(set)

  const { now, openingAt, ask, seeAround, open, leave } = useAsking({
    entry: location.key,
    // Where the reader may be, the map waits until that is known, so that it does not travel there.
    opensAt: () => (!set && !toShow && settings.get().location === 'always' ? null : around(toShow?.at ?? DOWNTOWN)),
    answered: answerCame,
    came: (next) => {
      brought.current = next.id
      // A step of its own, unless this one showed no places yet. The button stays where it is.
      void navigate('/', { state: { set: next.id }, replace: !own, preventScrollReset: true })
    },
  })

  const chosenSettings = useSettings()
  const position = usePosition()
  const permission = usePermission()
  const offered = chosenSettings.location !== 'never'
  // Until the reader has given their location once, to the app or for good to the browser. Not where
  // the browser will not ask, because it was refused.
  const asks = permission === 'prompt' || permission === 'unknown'
  const note = set && offered && !position && asks && <p className="offer-note">{words.places.offer}</p>
  // The promise to open here, and that the browser wants to ask before the app can, hold only while
  // the setting says so. The second one only until the reader has answered: then the browser has the
  // answer, or, after a yes for one visit, the app has the position.
  const answered = !asks || position !== null
  const broken =
    (set?.notice === 'opensHere' && chosenSettings.location !== 'always') ||
    (set?.notice === 'askAgain' && (chosenSettings.location !== 'always' || answered))
  const notices = [
    broken ? null : set?.notice,
    set?.also,
    !missing && dots.failed ? 'othersNotLoaded' as const : null,
    preview.failed ? 'placeNotLoaded' as const : null,
  ].flatMap((one) => one ?? [])
  // With the map still held back, its sign of loading says that the reader is looked for.
  const messages = openingAt ? <Messages now={now} ask={ask} /> : null
  const allPlaces = set && !missing && (
    <AllPlaces
      on={dots.on}
      busy={dots.busy}
      turn={(on) => {
        preview.leave()
        dots.turn(on)
      }}
    />
  )
  // Until then the heading has not got the place's name, which a screen reader should hear only once.
  const heading = useHeading(words.name, !toShow || now?.trouble != null)

  // Stable, as the stand-in for a map that did not load asks for.
  const [noMap] = useState(() => () => {
    setMissing(true)
    announce(listed.current ? words.map.missingWithList : words.map.missing, words.map.loading)
  })
  const [onReady] = useState(() => () => setMapReady(true))

  /** What is searched without a map to see: the last part that was asked for. */
  function lastAsked(last: PlaceSet): Request {
    if (!last.around) return { section: last.section }
    // "Never" stops asking for the area around the reader: downtown, as opening does.
    return settings.get().location === 'never' ? { section: around(DOWNTOWN) } : { section: last.section, stillAround: true }
  }

  /** "Search this area": what is in sight of the map, or the last part if there is none yet. */
  function searchHere(last: PlaceSet) {
    const seen = map.current?.section()
    void ask(seen ? { section: seen } : lastAsked(last), 'new')
  }

  function select(qid: string) {
    if (!set) return
    preview.leave()
    sets.select(set.id, qid)
    chosen.current = true
    redraw()
  }

  useLayoutEffect(() => {
    listed.current = set !== null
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

  useEffect(() => {
    if (!missing && dots.failed) announce(words.places.othersNotLoaded)
  }, [missing, dots.failed])

  // Back or forward brought another set: nothing else says so.
  function toldWhatChanged() {
    const before = stepShowed.current
    const byClick = brought.current
    stepShowed.current = set?.id ?? null
    brought.current = null
    if (!before || !place || set?.id === before || set?.id === byClick) return
    announce(words.places.chosenNow(place.label))
  }

  useEffect(() => {
    toldWhatChanged()
    leave()
    preview.leave()
    if (own) return sets.see(own.id)
    if (toShow) return void ask({ section: around(toShow.at), include: toShow.qid }, null)
    const last = sets.lastShown()
    if (last) void navigate('/', { state: { set: last.id }, replace: true, preventScrollReset: true })
    else void open()
    // eslint-disable-next-line react-hooks/exhaustive-deps -- Only a step in the history starts something.
  }, [location.key])

  return (
    <div className={missing ? 'explore' : 'explore mapped'} {...onScreen}>
      <Panel heading={heading} place={place} waiting={preview.waiting} notices={notices} position={position} />

      <div className="stage">
        {missing ? (
          <p className="small">{set ? words.map.missingWithList : words.map.missing}</p>
        ) : (
          <MapBoundary onBroken={noMap}>
            {openingAt && (
              <MapView
                set={set}
                opening={openingAt}
                handle={map}
                onSelect={select}
                onView={(view) => {
                  if (set) sets.look(set.id, view)
                }}
                // Without a set there is nothing that the place of a dot could stand beside, and no switch either.
                dots={set && dots.places}
                onDot={(qid) => {
                  if (set) void preview.open(set.id, qid)
                }}
                onReady={onReady}
                onMissing={noMap}
                creditPlace={creditPlace}
              />
            )}
          </MapBoundary>
        )}
        {!missing && !mapReady && (openingAt || now?.asking) && (
          <div className="map-wait">
            {openingAt ? (
              <Wait key="map" what={words.map.loading} />
            ) : (
              <Wait key="reader" what={now?.looking ? words.places.looking : words.places.loading} />
            )}
          </div>
        )}
        {/* Not among the buttons at the foot: there it breaks their row, and the map would have to be smaller. */}
        {!below && allPlaces}
        <div className="controls">
          {/* What always lies on the map, which therefore keeps room for it. */}
          <div className="offers">
            {set && (
              <button
                type="button"
                className="button"
                aria-busy={now?.by === 'new'}
                onClick={() => searchHere(set)}
              >
                {missing ? words.places.newWithoutMap : words.places.new}
              </button>
            )}
            {set && offered && (
              <button type="button" className="button" aria-busy={now?.by === 'around'} onClick={() => void seeAround()}>
                {words.places.around}
              </button>
            )}
            {!below && note}
          </div>
          {!below && messages}
        </div>
        {!missing && <div className="credit-place" ref={setCreditPlace} />}
      </div>
      {below && (
        <div className="below">
          {/* A phone's map has no corner to spare: the switch would hide signs, or make the map smaller. */}
          {allPlaces}
          {note}
          {messages}
        </div>
      )}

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
