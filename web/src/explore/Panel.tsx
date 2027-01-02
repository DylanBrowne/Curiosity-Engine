import type { Ref } from 'react'
import { Link } from 'react-router'
import type { PlaceCard } from '../api/client.ts'
import { distance, meters, type Point } from '../geo.ts'
import { Wait } from '../frame/Wait.tsx'
import { Credits } from '../parts/Credits.tsx'
import { Picture } from '../parts/Picture.tsx'
import { sentence } from '../parts/sentence.ts'
import { useShownImage } from '../parts/useShownImage.ts'
import { useSettings } from '../settings/settings.ts'
import { words } from '../words.ts'
import type { Notice } from './sets.ts'

/** The chosen place: its name, the reason to go and the way to its page, then its picture. */
export function Panel({ heading, place, waiting, notices, position }: {
  heading: Ref<HTMLHeadingElement>
  place: PlaceCard | null
  /** The place of a dot is on its way. Until it comes, the one before stays. */
  waiting: boolean
  /** What came with the places, and what became of the others. */
  notices: (Exclude<Notice, null> | 'othersNotLoaded' | 'placeNotLoaded')[]
  /** Where the reader is, if that is known. */
  position: Point | null
}) {
  const [image, onFail] = useShownImage(place?.image)
  const pageOfPlace = place ? `/items/${place.qid}` : null
  const unit = useSettings().distances
  const far = place && position ? distance(meters(position, place.location), unit) : null

  return (
    <section className={image ? 'reading' : 'reading bare'} aria-label={words.places.chosen}>
      <div className="words">
        {waiting && <Wait what={words.places.loadingPlace} />}
        {notices.map((notice) => <p key={notice} className="small notice">{words.places[notice]}</p>)}
        {/* Always the same element, so that the focus stays on it while the places come. */}
        <h1 ref={heading} tabIndex={-1}>
          {place?.label ?? words.explore}
        </h1>
        {place?.hook && <p className="hook">{place.hook.text}</p>}
        {place && !place.hook && place.description && <p className="hook">{sentence(place.description)}</p>}
        {place && !place.hook && <p className="small">{words.places.lesser}</p>}
        {far && <p className="small">{words.places.fromYou(far)}</p>}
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
          {far && <p className="credit">{words.item.straightLines}</p>}
        </>
      )}
    </section>
  )
}
