// What Explore asks for and what becomes of it: the places of a part of the map, and the places
// around the reader, after a click or when the app opens. One request at a time.
import { useEffect, useRef, useState } from 'react'
import { announce } from '../frame/announce.ts'
import { around, DOWNTOWN, type Section } from '../geo.ts'
import { settings } from '../settings/settings.ts'
import { words } from '../words.ts'
import { locate, permissionState } from './locate.ts'
import { nextSet } from './next.ts'
import { sets, type Notice, type PlaceSet } from './sets.ts'

// `around`: a request around the reader, whose answer counts as a yes. `stillAround`: the same part
// asked again, which is no new yes. The sides of both are those around the reader.
export type Request = { section: Section | null; include?: string; notice?: Notice; around?: boolean; stillAround?: boolean }
// The button that was clicked, null if the screen asked by itself.
type Button = 'new' | 'retry' | 'region' | 'around'
export type Trouble =
  // With what was asked, for another try.
  | { what: 'failed'; request: Request }
  | { what: 'empty' | 'emptyAround' | 'denied' | 'notShared' | 'notFound' }
// What became of the last request made from a step in the history.
type Status = { entry: string; asking: boolean; looking: boolean; by: Button | null; trouble: Trouble | null }
const never = () => settings.get().location === 'never'
// A request around the reader, whose sides must not be used or sent once they chose "Never".
const ofReader = (request: Request) => request.around === true || request.stillAround === true
const refused = (request: Request) => ofReader(request) && never()
// What runs: a search for the reader with the request around them, or the request of an area.
// `lookingSince` is set while a search that was asked for with a click has no location yet.
type Running = { entry: string; kind: 'area' | 'around'; stop: AbortController; lookingSince?: number }

// A browser can leave a search without any answer. After this, another click begins it anew.
const ANEW_AFTER_MS = 10_000

// What the set says if the app could not open at the location.
const atOpening = { denied: 'notAllowed', notShared: 'notSharedAtOpening', notFound: 'notLocated' } as const

// The signs of loading that a request of Explore shows. Its result ends them.
const signs = [words.places.loading, words.places.looking]

const said = {
  failed: words.trouble.notLoaded,
  empty: words.places.none,
  emptyAround: words.places.noneAround,
  denied: words.places.denied,
  notShared: words.places.notShared,
  notFound: words.places.notFound,
}

/**
 * `entry` is the step in the history. `opensAt` is where the map opens if there is no set yet, null
 * while that is not known. `answered` is called when an answer came, `came` when it is a set.
 */
export function useAsking({ entry, opensAt, answered, came }: {
  entry: string
  opensAt: () => Section | null
  answered: () => void
  came: (set: PlaceSet) => void
}) {
  const [status, setStatus] = useState<Status | null>(null)
  const [openingAt, setOpeningAt] = useState(opensAt)
  const running = useRef<Running | null>(null)
  // How often the screen has begun to open: only the latest opening says where the map opens.
  const openings = useRef(0)
  const mounted = useRef(false)

  const now = status?.entry === entry ? status : null
  // Nor is what became of the requests of another step kept: one can come back to it.
  if (status && !now) setStatus(null)
  // Another try would send what "Never" forbids. Without places it asks for downtown instead.
  if (now?.trouble?.what === 'failed' && refused(now.trouble.request) && sets.lastShown()) {
    setStatus({ ...now, trouble: null })
  }

  /**
   * Null if the same is on its way: a second click does not ask twice. Anything else gives way, and
   * so does a search that has waited too long.
   */
  function start(kind: Running['kind']): Running | null {
    const since = running.current?.lookingSince
    const stuck = since !== undefined && Date.now() - since > ANEW_AFTER_MS
    if (running.current?.kind === kind && !stuck) return null
    running.current?.stop.abort()
    return (running.current = { entry, kind, stop: new AbortController() })
  }

  function show(mine: Running, by: Button | null, looking: boolean) {
    // What could not be loaded stays, with its button, while the next request is on its way. A word
    // about the location does not.
    const before = now?.trouble
    const aboutLocation = before?.what === 'denied' || before?.what === 'notShared' || before?.what === 'notFound'
    const lasting = before && !aboutLocation ? before : null
    setStatus({ entry: mine.entry, asking: true, looking, by, trouble: lasting })
  }

  function done() {
    running.current = null
    answered()
  }

  function wentWrong(mine: Running, trouble: Trouble) {
    done()
    setStatus({ entry: mine.entry, asking: false, looking: false, by: null, trouble })
    announce(said[trouble.what], ...signs)
  }

  /**
   * Asks for the places and shows them. That the part has none, or that the answer is no longer
   * wanted, is left to the caller.
   */
  async function load(mine: Running, request: Request): Promise<'done' | 'empty' | 'dropped'> {
    // The first yes: who never chose this setting is taken to want it from now on. Asked when the
    // answer is there, since another tab may have chosen meanwhile.
    const firstYes = () => request.around === true && !settings.chose('location')
    let next
    try {
      next = await nextSet(
        // After "Never" nothing is said about the location.
        {
          ...request,
          around: ofReader(request),
          notice: () => (never() ? undefined : firstYes() ? 'opensHere' : request.notice),
          unwanted: () => refused(request),
        },
        mine.stop.signal,
      )
    } catch {
      if (running.current !== mine) return 'done'
      if (refused(request)) return 'dropped'
      wentWrong(mine, { what: 'failed', request })
      return 'done'
    }
    if (running.current !== mine) return 'done'
    if (next === 'empty' || next === 'dropped') return next
    done()
    // Only now that there are places around the reader: the sentence promises them.
    if (next.notice === 'opensHere') settings.set({ location: 'always' })
    // The status stays until the new step is there: a button that left before it would hand the
    // focus to a heading that does not have the place's name yet.
    const sentences = [next.notice, next.also].flatMap((one) => (one ? [words.places[one]] : []))
    announce(words.places.came(next.places.length, ...sentences), ...signs)
    came(next)
    return 'done'
  }

  /** "Never" was chosen under a search: what is on the screen stays, and without places it is downtown. */
  async function withoutReader(mine: Running) {
    if (sets.lastShown()) {
      done()
      return setStatus(null)
    }
    if ((await load(mine, { section: around(DOWNTOWN) })) === 'empty') wentWrong(mine, { what: 'empty' })
  }

  async function ask(request: Request, by: Button | null) {
    const mine = start('area')
    if (!mine) return
    show(mine, by, false)
    if (refused(request)) return withoutReader(mine)
    const got = await load(mine, request)
    if (got === 'dropped') await withoutReader(mine)
    if (got === 'empty') wentWrong(mine, { what: request.around ? 'emptyAround' : 'empty' })
  }

  /** The places around the reader, asked with a click. This is when the browser may ask them. */
  async function seeAround() {
    const mine = start('around')
    if (!mine) return
    show(mine, 'around', true)
    mine.lookingSince = Date.now()
    const found = await locate(10_000, mine.stop.signal)
    delete mine.lookingSince
    if (running.current !== mine) return
    // "Never", chosen meanwhile in another tab.
    if (never()) return withoutReader(mine)
    if (typeof found === 'string') return wentWrong(mine, { what: found })
    show(mine, 'around', false)
    const got = await load(mine, { section: around(found), around: true })
    if (got === 'dropped') await withoutReader(mine)
    if (got === 'empty') wentWrong(mine, { what: 'emptyAround' })
  }

  /**
   * The first places of a tab: around the reader if they want that and the browser has nothing to
   * ask, otherwise around downtown.
   */
  async function open() {
    const mine = start('area')
    if (!mine) return
    const opening = ++openings.current
    const latest = () => opening === openings.current
    show(mine, null, false)
    const downtown = around(DOWNTOWN)
    let request: Request = { section: downtown }
    const may = settings.get().location === 'always' ? await permissionState() : null
    if (may === 'granted' && running.current === mine) {
      mine.kind = 'around'
      show(mine, null, true)
      const found = await locate(3_000, mine.stop.signal)
      // "Never", chosen meanwhile in another tab: downtown, and nothing is said about the location.
      if (!never()) {
        if (typeof found === 'string') request.notice = atOpening[found]
        else request = { section: around(found), around: true }
      }
    } else if (may && may !== 'granted') {
      // The app opens downtown without making the browser ask, and says why. `load` drops the
      // sentence after "Never".
      request.notice = may === 'denied' ? 'notAllowed' : 'askAgain'
    }
    if (running.current !== mine) {
      // Something else took over, such as "Show on the map": nothing else says where the map opens.
      if (latest()) setOpeningAt(downtown)
      return
    }
    // Around the reader there may be nothing: the map waits until the places are known, so that it
    // does not open there and travel to downtown.
    if (!request.around) setOpeningAt(request.section)
    show(mine, null, false)
    const got = await load(mine, request)
    if (request.around && latest()) setOpeningAt(got === 'done' ? request.section : downtown)
    if (got === 'dropped') await withoutReader(mine)
    if (got !== 'empty') return
    // Nothing around the reader: downtown, which has places, with a second request.
    if (!request.around || (await load(mine, { section: downtown, notice: 'nothingAround' })) === 'empty') {
      wentWrong(mine, { what: 'empty' })
    }
  }

  /** Gives up what was asked from another step in the history: its answer is no longer wanted. */
  function leave() {
    if (!running.current || running.current.entry === entry) return
    running.current.stop.abort()
    running.current = null
  }

  useEffect(() => {
    mounted.current = true
    return () => {
      mounted.current = false
      // Strict mode takes the screen away and puts it back at once. Only if it stays away is the
      // request given up, so that opening sends one request and not two.
      queueMicrotask(() => {
        if (mounted.current) return
        running.current?.stop.abort()
        running.current = null
      })
    }
  }, [])

  return { now, openingAt, ask, seeAround, open, leave }
}
