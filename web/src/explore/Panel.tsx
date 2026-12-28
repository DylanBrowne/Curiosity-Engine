import { useState, type Ref } from 'react'
import type { PlaceCard } from '../api/client.ts'
import { Credits } from '../parts/Credits.tsx'
import { Picture } from '../parts/Picture.tsx'
import { isWeb } from '../parts/web.ts'
import { words } from '../words.ts'
import type { Notice } from './sets.ts'

const sentence = (text: string) => text.charAt(0).toUpperCase() + text.slice(1)

/** The chosen place: its name and the reason to go, then its picture. */
export function Panel({ heading, place, notice }: {
  heading: Ref<HTMLHeadingElement>
  place: PlaceCard | null
  notice: Notice
}) {
  const [failed, setFailed] = useState<string[]>([])
  const image = place?.image && isWeb(place.image.thumbUrl) && !failed.includes(place.image.thumbUrl) ? place.image : null

  return (
    <section className={image ? 'reading' : 'reading bare'} aria-label={words.places.chosen}>
      <div className="words">
        {notice && <p className="small notice">{words.places[notice]}</p>}
        {/* Always the same element, so that the focus stays on it while the places come. */}
        <h1 ref={heading} tabIndex={-1}>
          {place?.label ?? words.explore}
        </h1>
        {place?.hook && <p className="hook">{place.hook.text}</p>}
        {place && !place.hook && place.description && <p className="hook">{sentence(place.description)}</p>}
        {place && !place.hook && <p className="small">{words.places.lesser}</p>}
      </div>
      {place && (
        <>
          {image && (
            <div className="photo">
              <Picture
                key={image.thumbUrl}
                image={image}
                alt={words.places.photoOf(place.label)}
                onFail={() => setFailed((before) => [...before, image.thumbUrl])}
              />
            </div>
          )}
          <Credits key={place.qid} hook={place.hook} image={image} />
        </>
      )}
    </section>
  )
}
