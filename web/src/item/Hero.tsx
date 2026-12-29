import type { Ref } from 'react'
import { useNavigate } from 'react-router'
import type { Page } from '../api/client.ts'
import { Credits } from '../parts/Credits.tsx'
import { Picture } from '../parts/Picture.tsx'
import { sentence } from '../parts/sentence.ts'
import { useShownImage } from '../parts/useShownImage.ts'
import { showState } from '../explore/show.ts'
import { words } from '../words.ts'
import { Directions } from './Directions.tsx'
import { shownHook } from './shownHook.ts'

/** The top of a page: the name, the reason to go or what stands for it, the way there and the picture. */
export function Hero({ page, heading }: { page: Page; heading: Ref<HTMLHeadingElement> }) {
  const [image, onFail] = useShownImage(page.image)
  const place = page.kind === 'place'
  const unsuggested = place && !page.suggested
  const hook = shownHook(page)
  // Without a story the description takes the large place, as on Explore.
  const lesser = place && page.suggested && !page.hook

  return (
    <div className={image ? 'hero' : 'hero bare'}>
      <div className="words">
        <h1 ref={heading} tabIndex={-1}>
          {page.label}
        </h1>
        {page.description && <p className={lesser ? 'hook' : 'what'}>{sentence(page.description)}</p>}
        {hook && <p className="hook">{hook.text}</p>}
        {lesser && <p className="what">{words.places.lesser}</p>}
        {unsuggested && <p className="what">{words.item.notSuggested}</p>}
        {page.suggested && page.location && (
          <div className="actions">
            <Directions point={page.location} />
            <ShowOnMap state={showState(page.qid, page.location)} />
          </div>
        )}
        <Credits hook={hook} image={image} />
      </div>
      {image && (
        <div className="well">
          <Picture image={image} alt={words.places.photoOf(page.label)} onFail={onFail} />
        </div>
      )}
    </div>
  )
}

/**
 * A button and no link: its address could only be that of the map, which opened in a new tab would
 * show places around downtown without this one.
 */
function ShowOnMap({ state }: { state: ReturnType<typeof showState> }) {
  const navigate = useNavigate()
  return (
    <button type="button" className="button" onClick={() => void navigate('/', { state })}>
      {words.item.showOnMap}
    </button>
  )
}
