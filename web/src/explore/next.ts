// The rules for a new set of places: nothing comes twice until all of a section were shown, unless a
// place was asked for, which comes with others around it.
import { getPlaces, type PlaceCard } from '../api/client.ts'
import type { Section } from '../geo.ts'
import { sets, type Notice, type PlaceSet } from './sets.ts'

// As many as the API gives at once.
const FULL = 8

/** Asks for the next places and stores them. 'empty' if the section has none, 'dropped' if unwanted. */
export async function nextSet(
  // `notice` is said with the set, before anything about its places. As a function it is asked once
  // the answer is there. `around`: it is around the reader. `unwanted` is asked after each answer.
  { section, include, notice, around, unwanted }: {
    section: Section | null
    include?: string
    notice?: Notice | (() => Notice | undefined)
    around?: boolean
    unwanted?: () => boolean
  },
  signal?: AbortSignal,
): Promise<PlaceSet | 'empty' | 'dropped'> {
  const ask = async (exclude: string[]) => {
    const answer = await getPlaces({ section: section ?? undefined, include, exclude }, signal)
    // A request that was canceled after its answer arrived must not change anything either.
    signal?.throwIfAborted()
    return answer
  }

  let answer = await ask(sets.shown())
  if (unwanted?.()) return 'dropped'
  // Whoever asks for a place wants to see what is around it, not only what is new there.
  const tooFew = include !== undefined && answer.places.length < FULL && answer.places.length < answer.total
  const startsOver = !tooFew && answer.places.length === 0 && answer.total > 0
  if (tooFew || startsOver) {
    answer = await ask(sets.shownOutside(section))
    if (unwanted?.()) return 'dropped'
  }
  // Only now: if the request fails, trying again has to start over too.
  if (startsOver) sets.forgetIn(section)
  const first = firstOf(answer.places, include)
  if (!first) return 'empty'

  const given = typeof notice === 'function' ? notice() : notice
  const ofPlaces = startsOver ? 'startedOver' : !tooFew && answer.remaining === 0 ? 'last' : null
  const set: PlaceSet = {
    // Not randomUUID, which browsers only offer to pages that come over a secure connection.
    id: `${Date.now().toString(36)}-${Math.random().toString(36).slice(2)}`,
    places: answer.places,
    selected: first.qid,
    section,
    view: null,
    notice: given ?? ofPlaces,
    // The first yes: that the app opens here from now on does not take the place of the other.
    ...(given === 'opensHere' && ofPlaces && { also: ofPlaces }),
    ...(around && { around }),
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
