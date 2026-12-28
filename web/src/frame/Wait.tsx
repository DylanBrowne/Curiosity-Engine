import { useEffect, useState } from 'react'
import { announce } from './announce.ts'

/** The sign of loading. Not at once, so that a quick answer does not make the screen flicker. */
export function Wait({ what }: { what: string }) {
  const [late, setLate] = useState(false)
  useEffect(() => {
    const timer = setTimeout(() => {
      setLate(true)
      announce(what)
    }, 300)
    return () => clearTimeout(timer)
  }, [what])
  return late ? <p className="small">{what}</p> : null
}
