import { words } from '../words.ts'
import './AllPlaces.css'

/** The switch for the quiet dots of the map. */
export function AllPlaces({ on, busy, turn }: { on: boolean; busy: boolean; turn: (on: boolean) => void }) {
  return (
    <button type="button" role="switch" className="button all-places" aria-checked={on} aria-busy={busy} onClick={() => turn(!on)}>
      <span className="track" aria-hidden="true" />
      <span>{words.places.others}</span>
    </button>
  )
}
