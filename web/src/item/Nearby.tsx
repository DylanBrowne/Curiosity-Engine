import { Fragment, useEffect, useLayoutEffect, useRef } from 'react'
import { Link } from 'react-router'
import type { Neighbor, Page } from '../api/client.ts'
import { announce } from '../frame/announce.ts'
import { Trouble } from '../frame/Trouble.tsx'
import { Wait } from '../frame/Wait.tsx'
import { distance } from '../geo.ts'
import { ExternalLink } from '../parts/ExternalLink.tsx'
import { Plate } from '../parts/Plate.tsx'
import { useSettings } from '../settings/settings.ts'
import { words } from '../words.ts'
import { otherNearby, type Held } from './pages.ts'
import { Section } from './Section.tsx'

// The page whose places nearby are on the screen. It outlives the part, so that an answer asked for
// before the reader left is still said when they are back on that page.
let onScreen: string | null = null

/** The places close by, and others on request. They are no step in the history. */
export function Nearby({ page, held }: { page: Page; held: Held | null }) {
  const unit = useSettings().distances
  const button = useRef<HTMLButtonElement>(null)
  // The button for another try had the focus, and will be gone with the answer.
  const retried = useRef(false)

  useEffect(() => {
    onScreen = page.qid
    return () => {
      onScreen = null
    }
  }, [page.qid])

  const failed = held?.failed ?? false
  const asking = held?.asking ?? false

  useLayoutEffect(() => {
    if (!retried.current || failed) return
    retried.current = false
    if (document.activeElement === document.body) button.current?.focus()
  }, [failed])

  async function others() {
    const came = await otherNearby(page.qid)
    // An answer about a page that is not on the screen is not said.
    if (!came || onScreen !== page.qid) return
    if (came === 'failed') return announce(words.trouble.notLoaded, words.places.loading)
    announce(words.places.came(came.count, came.startedOver ? words.places.startedOver : undefined), words.places.loading)
  }

  if (page.nearby.length === 0) return null
  // Without a map there is nothing that the numbers could belong to.
  const numbered = page.suggested
  const List = numbered ? 'ol' : 'ul'

  return (
    <Section title={words.item.nearby}>
      <List className={numbered ? 'near numbered' : 'near'}>
        {page.nearby.map(({ item, hook, distanceMeters }, index) => (
          <li key={item.qid}>
            <div className="top">
              {numbered && <Plate number={index + 1} lesser={!hook} chosen={false} />}
              <Link to={`/items/${item.qid}`}>{item.label}</Link>
              <span className="far">{distance(distanceMeters, unit)}</span>
            </div>
            <p>{hook ? hook.text : words.places.lesser}</p>
          </li>
        ))}
      </List>
      {held?.startedOver && <p className="small notice">{words.places.startedOver}</p>}
      <div className="after">
        <NearbyCredit places={page.nearby} />
        {page.nearbyTotal > page.nearby.length && (
          <div className="more">
            {asking && <Wait what={words.places.loading} />}
            {failed && (
              <Trouble
                busy={asking}
                onRetry={() => {
                  retried.current = true
                  void others()
                }}
              />
            )}
            <button ref={button} type="button" className="button" aria-busy={asking} onClick={() => void others()}>
              {words.item.otherNearby}
            </button>
          </div>
        )}
      </div>
    </Section>
  )
}

/** One line for all: how the distances are meant, and who the hooks are from. */
function NearbyCredit({ places }: { places: Neighbor[] }) {
  const from = (written: boolean) =>
    places.flatMap(({ item, hook }) => (hook && (hook.kind === 'written') === written ? [{ item, hook }] : []))
  const written = from(true)
  const music = from(false)
  const license = written[0]?.hook.source.licenseUrl ?? null

  const links = (list: typeof written) =>
    list.map(({ item, hook }, index) => (
      <Fragment key={item.qid}>
        {index > 0 && <span>{words.credit.comma}</span>}
        <ExternalLink href={hook.source.url}>{item.label}</ExternalLink>
      </Fragment>
    ))

  return (
    <p className="credit">
      <span>{words.item.straightLines}</span>
      {written.length > 0 && (
        <>
          <span>{words.credit.between}</span>
          <span>{words.credit.writtenList}</span>
          {links(written)}
          <span>{words.credit.comma}</span>
          <ExternalLink href={license}>{words.credit.bySa}</ExternalLink>
        </>
      )}
      {music.length > 0 && (
        <>
          <span>{words.credit.between}</span>
          <span>{words.credit.musicBrainz}</span>
          {links(music)}
        </>
      )}
    </p>
  )
}
