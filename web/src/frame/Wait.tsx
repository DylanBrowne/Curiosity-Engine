import { useEffect, useState } from 'react'

/** The sign of loading. Not at once, so that a quick answer does not make the screen flicker. */
export function Wait({ what }: { what: string }) {
  const [late, setLate] = useState(false)
  useEffect(() => {
    const timer = setTimeout(() => setLate(true), 300)
    return () => clearTimeout(timer)
  }, [])
  return late ? <p className="small">{what}</p> : null
}
