import type { Ref } from 'react'
import { Link } from 'react-router'
import type { PlaceCard } from '../api/client.ts'
import { Credits } from '../parts/Credits.tsx'
import { Picture } from '../parts/Picture.tsx'
import { sentence } from '../parts/sentence.ts'
import { useShownImage } from '../parts/useShownImage.ts'
import { words } from '../words.ts'
import type { Notice } from './sets.ts'

/** The chosen place: its name, the reason to go and the way to its page, then its picture. */
export function Panel({ heading, place, notice }: {
  heading: Ref<HTMLHeadingElement>
  place: PlaceCard | null
  notice: Notice
}) {
  const [image, onFail] = useShownImage(place?.image)
  const pageOfPlace = place ? `/items/${place.qid}` : null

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
        {pageOfPlace && (
          <Link className="button button-main" to={pageOfPlace}>
            {words.places.open}
          </Link>
        )}
      </div>
      {place && (
        <>
          {image && pageOfPlace && (
            // For the mouse only: two equal links in a row are noise for keyboard and screen reader.
            <Link className="photo" to={pageOfPlace} tabIndex={-1} aria-hidden="true">
              <Picture key={image.thumbUrl} image={image} alt={words.places.photoOf(place.label)} onFail={onFail} />
            </Link>
          )}
          <Credits key={place.qid} hook={place.hook} image={image} />
        </>
      )}
    </section>
  )
}
