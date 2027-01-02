import { ExternalLink } from '../parts/ExternalLink.tsx'
import { words } from '../words.ts'
import { mapVariables } from './style.ts'
import { useMapTheme } from './theme.ts'

/** Who the map is from. It is always there and never folds. */
export function MapCredit() {
  const theme = useMapTheme()
  return (
    <div className="map-credit" style={mapVariables[theme]}>
      <ExternalLink href="https://openfreemap.org">{words.map.credit.openFreeMap}</ExternalLink>
      <ExternalLink href="https://www.openmaptiles.org/">{words.map.credit.openMapTiles}</ExternalLink>
      <ExternalLink href="https://www.openstreetmap.org/copyright">{words.map.credit.osm}</ExternalLink>
    </div>
  )
}
