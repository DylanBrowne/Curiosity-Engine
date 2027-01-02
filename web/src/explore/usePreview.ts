// What a click on a dot brings: its place beside the map, like one of the 8. The newest choice
// wins, but new places, also those that were asked for before, take its place.
import { useEffect, useRef, useState } from 'react'
import { getPage, type Page, type PlaceCard } from '../api/client.ts'
import { announce } from '../frame/announce.ts'
import { pages } from '../item/pages.ts'
import { words } from '../words.ts'
import { sets } from './sets.ts'

/** What the map and the panel need of a page. Null for a topic, which has no place on the map. */
function cardOf({ qid, label, description, location, hook, image, source }: Page): PlaceCard | null {
  return location && { qid, label, description, location, hook, image, source }
}

/** `came` is called when the place is there, and when it cannot be. */
export function usePreview(came: () => void) {
  const [state, setState] = useState<'waiting' | 'failed' | null>(null)
  const running = useRef<{ qid: string; stop: AbortController } | null>(null)

  /** Something else was chosen: an answer that is still on its way is no longer wanted. */
  function leave() {
    running.current?.stop.abort()
    running.current = null
    setState(null)
  }

  /** Shows the place with the set of this ID. */
  async function open(set: string, qid: string) {
    // The second click of a double click.
    if (running.current?.qid === qid) return
    leave()
    const mine = (running.current = { qid, stop: new AbortController() })
    setState('waiting')
    let place: PlaceCard | null = null
    try {
      // Not kept among the pages: looking at many dots would push out those the reader has opened.
      place = cardOf(pages.get(qid) ?? (await getPage(qid, mine.stop.signal)))
    } catch {
      // Told below.
    }
    if (running.current !== mine) return
    running.current = null
    setState(place ? null : 'failed')
    if (place) sets.preview(set, place)
    announce(place ? words.places.chosenNow(place.label) : words.places.placeNotLoaded, words.places.loadingPlace)
    came()
  }

  useEffect(() => () => {
    running.current?.stop.abort()
    running.current = null
  }, [])

  return { waiting: state === 'waiting', failed: state === 'failed', open, leave }
}
