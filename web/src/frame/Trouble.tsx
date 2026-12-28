import { words } from '../words.ts'
import { useHeading } from './useHeading.ts'
import './Trouble.css'

/** Something could not be loaded. What is already on the screen stays. */
export function Trouble({ busy, onRetry }: { busy: boolean; onRetry: () => void }) {
  return (
    <div className="trouble">
      <p>{words.trouble.notLoaded}</p>
      <button type="button" className="button" aria-busy={busy} onClick={onRetry}>
        {words.trouble.retry}
      </button>
    </div>
  )
}

/** Stands in for a screen that failed. It says nothing about the error, which may hold a position. */
export function BrokenScreen() {
  const heading = useHeading(words.trouble.broken)
  return (
    <div>
      <h1 ref={heading} tabIndex={-1}>
        {words.trouble.broken}
      </h1>
      <button type="button" className="button" onClick={() => window.location.reload()}>
        {words.trouble.retry}
      </button>
    </div>
  )
}
