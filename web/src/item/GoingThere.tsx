import { Suspense, useState } from 'react'
import type { Address, Neighbor, Page, Visit } from '../api/client.ts'
import { announce } from '../frame/announce.ts'
import { Wait } from '../frame/Wait.tsx'
import type { Point } from '../geo.ts'
import { lazyMap } from '../map/lazyMap.ts'
import { MapBoundary } from '../map/MapBoundary.tsx'
import type { SmallMapProps } from '../map/SmallMap.tsx'
import { ExternalLink } from '../parts/ExternalLink.tsx'
import { isWeb } from '../parts/web.ts'
import { words } from '../words.ts'
import { Section } from './Section.tsx'

const SmallMap = lazyMap<SmallMapProps>(() => import('../map/SmallMap.tsx'))

/** For a suggested place: where it is, and what OpenStreetMap knows about a visit. */
export function GoingThere({ page, location }: { page: Page; location: Point }) {
  return (
    <Section title={words.item.goingThere} className="going">
      <Where label={page.label} location={location} near={page.nearby} />
      {page.visit && <VisitFacts visit={page.visit} />}
    </Section>
  )
}

function Where({ label, location, near }: { label: string; location: Point; near: Neighbor[] }) {
  const [missing, setMissing] = useState(false)
  const [ready, setReady] = useState(false)
  const line = near.length ? words.map.missingWithList : words.map.missing
  // Stable, as the stand-in for a map that did not load asks for.
  const [noMap] = useState(() => () => {
    setMissing(true)
    announce(line)
  })
  const [onReady] = useState(() => () => setReady(true))
  if (missing) return <p className="small">{line}</p>

  return (
    // Its room is there before the map, so that going back finds the page at its height.
    <div className="small-map well">
      <MapBoundary onBroken={noMap}>
        <Suspense fallback={null}>
          <SmallMap place={{ label, location }} near={near} onMissing={noMap} onReady={onReady} />
        </Suspense>
      </MapBoundary>
      {!ready && (
        <div className="map-wait">
          <Wait what={words.map.loading} />
        </div>
      )}
    </div>
  )
}

// Its own entries only: the value comes from outside and could be "toString".
const isKnownAccess = (value: string): value is keyof typeof words.item.wheelchair => Object.hasOwn(words.item.wheelchair, value)

/** On one line, each piece of it only if it is known. */
function addressLine({ houseNumber, street, unit, city, state, postcode }: Address): string {
  const road = [houseNumber, street, unit && words.item.unit(unit)].filter(Boolean).join(' ')
  const region = [state, postcode].filter(Boolean).join(' ')
  return [road, city, region].filter(Boolean).join(words.credit.comma)
}

function VisitFacts({ visit: { address, website, wheelchair, snapshotAt, source } }: { visit: Visit }) {
  const access = wheelchair && isKnownAccess(wheelchair) ? wheelchair : null
  const time = snapshotAt ? Date.parse(snapshotAt) : NaN
  return (
    <>
      {(address || website || access) && (
        <div className="facts">
          {address && <span>{addressLine(address)}</span>}
          {website && (isWeb(website) ? <ExternalLink href={website}>{words.item.website}</ExternalLink> : <span>{website}</span>)}
          {access && <span>{words.item.wheelchair[access]}</span>}
        </div>
      )}
      <p className="credit">
        <ExternalLink href="https://www.openstreetmap.org/copyright">{words.credit.osm}</ExternalLink>
        <span>{words.credit.comma}</span>
        <ExternalLink href={source.url}>{words.item.entry}</ExternalLink>
        {!Number.isNaN(time) && (
          <>
            <span>{words.credit.between}</span>
            <span>{words.item.snapshot(time)}</span>
          </>
        )}
      </p>
    </>
  )
}
