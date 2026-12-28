import { useEffect, useReducer, useRef, useState } from 'react'
import { useLocation, useNavigate } from 'react-router'
import { announce } from '../frame/announce.ts'
import { Trouble } from '../frame/Trouble.tsx'
import { useHeading } from '../frame/useHeading.ts'
import { Wait } from '../frame/Wait.tsx'
import { around, DOWNTOWN, type Section } from '../geo.ts'
import { ExternalLink } from '../parts/ExternalLink.tsx'
import { words } from '../words.ts'
import { nextSet } from './next.ts'
import { Panel } from './Panel.tsx'
import { PlaceList } from './PlaceList.tsx'
import { sets } from './sets.ts'
import './Explore.css'

// What became of the last request made from a step in the history.
type Status = { entry: string; kind: 'asking' | 'failed' | 'empty'; section: Section | null }

/** The ID of the set that a step in the history shows, which a reload keeps. */
function setIn(state: unknown): string | null {
  if (typeof state !== 'object' || state === null || !('set' in state)) return null
  return typeof state.set === 'string' ? state.set : null
}

export function Explore() {
  const location = useLocation()
  const navigate = useNavigate()
  const heading = useHeading(words.name)
  const [, redraw] = useReducer((count: number) => count + 1, 0)
  const [status, setStatus] = useState<Status | null>(null)
  const pending = useRef<{ entry: string; stop: AbortController } | null>(null)
  const mounted = useRef(false)

  const id = setIn(location.state)
  const own = id === null ? null : sets.get(id)
  const set = own ?? sets.newest()
  const place = set ? (set.places.find((one) => one.qid === set.selected) ?? null) : null
  const now = status?.entry === location.key ? status : null

  function ask(section: Section | null) {
    if (pending.current) return
    const mine = { entry: location.key, stop: new AbortController() }
    pending.current = mine
    setStatus({ entry: mine.entry, kind: 'asking', section })
    nextSet({ section }, mine.stop.signal).then(
      (next) => {
        if (pending.current !== mine) return
        pending.current = null
        if (next === 'empty') return setStatus({ entry: mine.entry, kind: 'empty', section })
        setStatus(null)
        announce(words.places.came(next.places.length, next.notice ? words.places[next.notice] : undefined))
        // A step of its own, unless this one showed no places yet. The button stays where it is.
        void navigate('/', { state: { set: next.id }, replace: !own, preventScrollReset: true })
      },
      () => {
        if (pending.current !== mine) return
        pending.current = null
        setStatus({ entry: mine.entry, kind: 'failed', section })
      },
    )
  }

  useEffect(() => {
    // An answer for another step in the history is no longer wanted.
    if (pending.current && pending.current.entry !== location.key) {
      pending.current.stop.abort()
      pending.current = null
    }
    if (own) return
    const newest = sets.newest()
    if (newest) void navigate('/', { state: { set: newest.id }, replace: true, preventScrollReset: true })
    else ask(around(DOWNTOWN))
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
    <div className="explore">
      <Panel heading={heading} place={place} notice={set?.notice ?? null} />

      <div className="controls">
        {set && (
          <button type="button" className="button" aria-busy={now?.kind === 'asking'} onClick={() => ask(set.section)}>
            {words.places.new}
          </button>
        )}
        {now?.kind === 'asking' && <Wait what={words.places.loading} />}
        {now?.kind === 'failed' && <Trouble onRetry={() => ask(now.section)} />}
        {now?.kind === 'empty' && (
          <div className="trouble">
            <p>{words.places.none}</p>
            <button type="button" className="button" onClick={() => ask(null)}>
              {words.places.region}
            </button>
          </div>
        )}
      </div>

      {set && (
        <section className="set" aria-label={words.places.all}>
          <PlaceList
            places={set.places}
            selected={set.selected}
            onSelect={(qid) => {
              sets.select(set.id, qid)
              redraw()
            }}
          />
          <p className="credit">
            <span>{words.places.data}</span>
            <ExternalLink href="https://www.wikidata.org/">{words.places.wikidata}</ExternalLink>
          </p>
        </section>
      )}
    </div>
  )
}
