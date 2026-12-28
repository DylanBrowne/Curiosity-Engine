import { words } from '../words.ts'
import { useHeading } from './useHeading.ts'

/** Stands at `/` until Explore is built. */
export function Start() {
  const heading = useHeading(words.name)
  return (
    <>
      <h1 ref={heading} tabIndex={-1}>
        {words.start.heading}
      </h1>
      <p>{words.start.what}</p>
    </>
  )
}
