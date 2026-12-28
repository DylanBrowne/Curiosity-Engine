import './Plate.css'

/** The number that ties a place in a list to its sign on the map. A lesser-known one has another shape. */
export function Plate({ number, lesser, chosen }: { number: number; lesser: boolean; chosen: boolean }) {
  // Hidden from screen readers: the list they read has its own order.
  return (
    <span className={`plate${lesser ? ' lesser' : ''}${chosen ? ' chosen' : ''}`} aria-hidden="true">
      <span>{number}</span>
    </span>
  )
}
