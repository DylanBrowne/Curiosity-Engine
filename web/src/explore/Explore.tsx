import { useEffect, useLayoutEffect, useReducer, useRef, useState } from 'react'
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
// `trouble` is what went wrong. It stays, with its button, while the next request is on its way.
type Status = { entry: string; section: Section | null; asking: boolean; trouble: 'failed' | 'empty' | null }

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
  // What had the focus when an answer came, and whether a place was chosen: both matter only
  // once the screen shows the result.
  const focused = useRef<Element | null>(null)
  const chosen = useRef(false)

  const id = setIn(location.state)
  const own = id === null ? null : sets.get(id)
  const set = own ?? sets.newest()
  const place = set ? (set.places.find((one) => one.qid === set.selected) ?? null) : null
  const now = status?.entry === location.key ? status : null

  function ask(section: Section | null) {
    if (pending.current) return
    const mine = { entry: location.key, stop: new AbortController() }
    pending.current = mine
    const request = { entry: mine.entry, section }
    setStatus({ ...request, asking: true, trouble: now?.trouble ?? null })

    const answered = () => {
      pending.current = null
      focused.current = document.activeElement
    }
    const wentWrong = (trouble: 'failed' | 'empty') => {
      setStatus({ ...request, asking: false, trouble })
      announce(trouble === 'failed' ? words.trouble.notLoaded : words.places.none)
    }
    nextSet({ section }, mine.stop.signal).then(
      (next) => {
        if (pending.current !== mine) return
        answered()
        if (next === 'empty') return wentWrong('empty')
        setStatus(null)
        announce(words.places.came(next.places.length, next.notice ? words.places[next.notice] : undefined))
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
    // A button that was taken away would leave the focus nowhere.
    if (focused.current && !focused.current.isConnected) heading.current?.focus()
    focused.current = null

    if (!chosen.current) return
    chosen.current = false
    const title = heading.current
    if (!title) return
    const { top, bottom } = title.getBoundingClientRect()
    if (top >= 0 && bottom <= window.innerHeight) return
    const behavior = document.documentElement.dataset.motion === 'less' ? 'auto' : 'smooth'
    title.scrollIntoView({ block: 'nearest', behavior })
  })

  useEffect(() => {
    // An answer for another step in the history is no longer wanted.
    if (pending.current && pending.current.entry !== location.key) {
      pending.current.stop.abort()
      pending.current = null
      setStatus(null)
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
          <button type="button" className="button" aria-busy={now?.asking ?? false} onClick={() => ask(set.section)}>
            {words.places.new}
          </button>
        )}
        {now?.asking && <Wait what={words.places.loading} />}
        {now?.trouble === 'failed' && <Trouble busy={now.asking} onRetry={() => ask(now.section)} />}
        {now?.trouble === 'empty' && (
          <div className="trouble">
            <p>{words.places.none}</p>
            <button type="button" className="button" aria-busy={now.asking} onClick={() => ask(null)}>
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
              chosen.current = true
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
