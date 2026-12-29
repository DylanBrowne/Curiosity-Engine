// The pages that were opened, so that going back to one needs no request. In memory only: after a
// reload they are asked for again, with other places nearby.
import type { LoaderFunctionArgs } from 'react-router'
import { ApiError, getNearby, getPage, type NearbyPlaces, type Neighbor, type Page } from '../api/client.ts'

const MOST = 30
// The API takes no more IDs to leave out.
const MOST_SHOWN = 400

/** A page with what happened to its places nearby since it came. */
export type Held = {
  page: Page
  /** The IDs of the places nearby that it has shown, the newest last. */
  shown: string[]
  /** How many the API had left after its last answer, null before the first. */
  remaining: number | null
  startedOver: boolean
  asking: boolean
  failed: boolean
  /** The reader has unfolded the text about it, which changes the height of the page. */
  unfolded: boolean
}

// In the order in which they came or were gone to, the longest unused first.
const held = new Map<string, Held>()
// The page the reader went to last, which is the one on the screen if a page is. It is never pushed out.
let current = ''
const listeners = new Set<() => void>()

// A new object for each change, so that React sees it.
function change(qid: string, part: Partial<Held>) {
  const entry = held.get(qid)
  if (!entry) return
  held.set(qid, { ...entry, ...part })
  listeners.forEach((listener) => listener())
}

const ids = (places: Neighbor[]) => places.map((place) => place.item.qid)

export const pages = {
  get: (qid: string) => held.get(qid)?.page ?? null,
  entry: (qid: string) => held.get(qid) ?? null,
  /** The reader goes to this page. */
  visit(qid: string) {
    current = qid
    const entry = held.get(qid)
    if (!entry) return
    held.delete(qid)
    held.set(qid, entry)
  },
  keep(page: Page) {
    held.delete(page.qid)
    held.set(page.qid, { page, shown: ids(page.nearby), remaining: null, startedOver: false, asking: false, failed: false, unfolded: false })
    for (const oldest of held.keys()) {
      if (held.size <= MOST) break
      if (oldest !== current) held.delete(oldest)
    }
  },
  /** New places nearby take the place of the ones that were there. */
  replaceNearby(qid: string, places: Neighbor[], remaining: number | null = null, startedOver = false) {
    const entry = held.get(qid)
    if (!entry) return
    const before = startedOver ? [] : entry.shown
    change(qid, {
      page: { ...entry.page, nearby: places },
      shown: [...before, ...ids(places)].slice(-MOST_SHOWN),
      remaining,
      startedOver,
    })
  },
  unfold(qid: string, unfolded: boolean) {
    change(qid, { unfolded })
  },
  subscribe(listener: () => void) {
    listeners.add(listener)
    return () => listeners.delete(listener)
  },
  clear() {
    held.clear()
    current = ''
  },
}

export type Others = { count: number; startedOver: boolean } | 'failed'

/**
 * Asks for places nearby that the page has not shown, and after the last ones starts from the beginning.
 * Null if it asks already. It goes on if the reader leaves, and then only the held page changes.
 */
export async function otherNearby(page: Page): Promise<Others | null> {
  const { qid } = page
  // A page that was pushed out while it was on the screen is taken in again.
  if (!held.has(qid)) pages.keep(page)
  const entry = held.get(qid)!
  if (entry.asking) return null
  change(qid, { asking: true })

  try {
    let startedOver = entry.remaining === 0
    let answer: NearbyPlaces = await getNearby(qid, startedOver ? [] : entry.shown)
    if (!startedOver && answer.places.length === 0 && answer.total > 0) {
      startedOver = true
      answer = await getNearby(qid, [])
    }
    // The button is only there if there are places, so no answer without one can be used.
    if (answer.places.length === 0) throw new ApiError('failed')
    change(qid, { asking: false, failed: false })
    pages.replaceNearby(qid, answer.places, answer.remaining, startedOver)
    return { count: answer.places.length, startedOver }
  } catch {
    change(qid, { asking: false, failed: true })
    return 'failed'
  }
}

export type Answer = Page | 'notFound' | 'failed'

/**
 * A page that is held comes as it is, without a request. Any other comes as a promise, which the
 * router does not wait for, so that the screen is there at once. The promise never fails.
 */
export function loadItem({ params, request }: LoaderFunctionArgs): { qid: string; found: Page | Promise<Answer> } {
  const qid = params.qid ?? ''
  pages.visit(qid)
  const found =
    pages.get(qid) ??
    getPage(qid, request.signal).then(
      (page) => {
        // The answer to an older request can come last. What the reader has seen stays.
        if (!pages.get(page.qid)) pages.keep(page)
        return pages.get(page.qid) ?? page
      },
      (error: unknown): Answer => (error instanceof ApiError && error.kind === 'notFound' ? 'notFound' : 'failed'),
    )
  return { qid, found }
}
