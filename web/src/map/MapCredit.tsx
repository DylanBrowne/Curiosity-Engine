import { ExternalLink } from '../parts/ExternalLink.tsx'
import { words } from '../words.ts'
import { mapVariables } from './style.ts'

/** Who the map is from. It is always there and never folds. */
export function MapCredit() {
  return (
    <div className="map-credit" style={mapVariables}>
      <ExternalLink href="https://openfreemap.org">{words.map.credit.openFreeMap}</ExternalLink>
      <ExternalLink href="https://www.openmaptiles.org/">{words.map.credit.openMapTiles}</ExternalLink>
      <ExternalLink href="https://www.openstreetmap.org/copyright">{words.map.credit.osm}</ExternalLink>
    </div>
  )
}
