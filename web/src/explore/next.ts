// The rules for a new set of places: nothing comes twice until all of a section were shown.
import { getPlaces, type PlaceCard } from '../api/client.ts'
import type { Section } from '../geo.ts'
import { sets, type PlaceSet } from './sets.ts'

/** Asks for the next places and stores them. 'empty' if the section has none. */
export async function nextSet(
  { section, include }: { section: Section | null; include?: string },
  signal?: AbortSignal,
): Promise<PlaceSet | 'empty'> {
  const ask = async (exclude: string[]) => {
    const answer = await getPlaces({ section: section ?? undefined, include, exclude }, signal)
    // A request that was canceled after its answer arrived must not change anything either.
    signal?.throwIfAborted()
    return answer
  }

  let answer = await ask(sets.shown())
  const startsOver = answer.places.length === 0 && answer.total > 0
  if (startsOver) {
    answer = await ask(sets.shownOutside(section))
    // Only now: if the request fails, trying again has to start over too.
    sets.forgetIn(section)
  }
  const first = firstOf(answer.places, include)
  if (!first) return 'empty'

  const set: PlaceSet = {
    // Not randomUUID, which browsers only offer to pages that come over a secure connection.
    id: `${Date.now().toString(36)}-${Math.random().toString(36).slice(2)}`,
    places: answer.places,
    selected: first.qid,
    section,
    view: null,
    notice: startsOver ? 'startedOver' : answer.remaining === 0 ? 'last' : null,
  }
  sets.add(set)
  return set
}

/** The place that shows the most, unless one was asked for. */
function firstOf(places: PlaceCard[], include: string | undefined): PlaceCard | undefined {
  return (
    places.find((place) => place.qid === include) ??
    places.find((place) => place.hook && place.image) ??
    places.find((place) => place.hook) ??
    places[0]
  )
}
