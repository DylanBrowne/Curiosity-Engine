import { Link } from 'react-router'
import { words } from '../words.ts'
import { useHeading } from './useHeading.ts'

export function NotFound() {
  const heading = useHeading(words.nothingHere.heading)
  return (
    <>
      <h1 ref={heading} tabIndex={-1}>
        {words.nothingHere.heading}
      </h1>
      <p>
        <Link to="/">{words.nothingHere.back}</Link>
      </p>
    </>
  )
}
