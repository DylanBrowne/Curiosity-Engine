import type { PlaceCard } from '../api/client.ts'
import { Plate } from '../parts/Plate.tsx'
import { words } from '../words.ts'
import './PlaceList.css'

/** The places of a set, numbered like their signs on the map. */
export function PlaceList({ places, selected, onSelect }: {
  places: PlaceCard[]
  selected: string
  onSelect: (qid: string) => void
}) {
  return (
    <ol className="legend">
      {places.map((place, index) => (
        <li key={place.qid}>
          <button
            type="button"
            title={place.label.length > 45 ? place.label : undefined}
            aria-pressed={place.qid === selected}
            onClick={() => onSelect(place.qid)}
          >
            <Plate number={index + 1} lesser={!place.hook} chosen={place.qid === selected} />
            <span className="name">{place.label}</span>
            {!place.hook && <span className="visually-hidden">{words.places.lesserAfterName}</span>}
          </button>
        </li>
      ))}
    </ol>
  )
}
