// "Show on the map": the step in the history that leads from the page of a place to Explore carries
// the place, until Explore has a set for it.
import type { Point } from '../geo.ts'

export type Shown = { qid: string; at: Point }

export const showState = (qid: string, { lat, lon }: Point): { show: Shown } => ({ show: { qid, at: { lat, lon } } })

// The API refuses a side that is not on the earth, so such a position counts as none.
const within = (value: unknown, limit: number): value is number => typeof value === 'number' && Math.abs(value) <= limit

/** The place that a step asks to be shown. Null also for one that is broken or from an older version. */
export function placeToShow(state: unknown): Shown | null {
  if (typeof state !== 'object' || state === null || !('show' in state)) return null
  const { show } = state
  if (typeof show !== 'object' || show === null || !('qid' in show) || !('at' in show)) return null
  const { qid, at } = show
  if (typeof qid !== 'string' || !/^Q\d+$/.test(qid)) return null
  if (typeof at !== 'object' || at === null || !('lat' in at) || !('lon' in at)) return null
  const { lat, lon } = at
  return within(lat, 90) && within(lon, 180) ? { qid, at: { lat, lon } } : null
}
