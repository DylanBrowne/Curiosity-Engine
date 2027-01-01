import { useEffect, useState } from 'react'
import { announce, overtaken, soFar } from './announce.ts'

/** The sign of loading. Not at once, so that a quick answer does not make the screen flicker. */
export function Wait({ what }: { what: string }) {
  const [late, setLate] = useState(false)
  // Taken when the sign comes, not when its time starts: an answer can be faster than that.
  const [since] = useState(soFar)
  useEffect(() => {
    const timer = setTimeout(() => {
      if (overtaken(what, since)) return
      setLate(true)
      announce(what)
    }, 300)
    return () => clearTimeout(timer)
  }, [what, since])
  return late ? <p className="small">{what}</p> : null
}
