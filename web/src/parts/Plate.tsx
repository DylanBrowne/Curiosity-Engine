import './Plate.css'

/**
 * The number that ties a place in a list to its sign on the map. A lesser-known one has another shape.
 * A page's own place is in no list, so its sign has no number.
 */
export function Plate({ number, lesser, chosen }: { number?: number; lesser: boolean; chosen: boolean }) {
  // Hidden from screen readers: the list they read has its own order.
  return (
    <span className={`plate${lesser ? ' lesser' : ''}${chosen ? ' chosen' : ''}`} aria-hidden="true">
      <span>{number}</span>
    </span>
  )
}
