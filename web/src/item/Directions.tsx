// The way to a place, in an app of the reader's choice. Nothing goes to any of them before a click.
import { useEffect, useId, useRef, useState } from 'react'
import type { Point } from '../geo.ts'
import { settings, useSettings } from '../settings/settings.ts'
import { words } from '../words.ts'
import { directionsTo, type App } from './directionsTo.ts'
import '../parts/Dialog.css'
import './Directions.css'

const APPS: readonly App[] = ['google', 'apple', 'waze']

/** A button that asks which app, or, once one is remembered, a link that opens it. */
export function Directions({ point }: { point: Point }) {
  const app = useSettings().directions
  const [asking, setAsking] = useState(false)
  // The button or the link, whichever is there. It gets the focus back from the dialog.
  const opener = useRef<HTMLElement>(null)
  const closed = useRef(false)
  const keep = (element: HTMLElement | null) => {
    opener.current = element
  }

  useEffect(() => {
    if (asking || !closed.current) return
    closed.current = false
    opener.current?.focus()
  }, [asking])

  return (
    <>
      {app === 'ask' ? (
        <button ref={keep} type="button" className="button button-main" onClick={() => setAsking(true)}>
          {words.directions.open}
        </button>
      ) : (
        // What it shows is "Directions". A screen reader also hears which app opens.
        <a
          ref={keep}
          className="button button-main"
          href={directionsTo(app, point)}
          target="_blank"
          rel="noopener noreferrer"
          aria-label={words.directions.openIn(words.directions.apps[app])}
        >
          {words.directions.open}
        </a>
      )}
      {/* Not inside either of the two: a choice that is remembered must not take the dialog away under the click. */}
      {asking && (
        <Ask
          point={point}
          onClose={() => {
            closed.current = true
            setAsking(false)
          }}
        />
      )}
    </>
  )
}

function Ask({ point, onClose }: { point: Point; onClose: () => void }) {
  const dialog = useRef<HTMLDialogElement>(null)
  const [remember, setRemember] = useState(false)
  const title = useId()

  useEffect(() => {
    if (dialog.current && !dialog.current.open) dialog.current.showModal()
  }, [])

  return (
    <dialog ref={dialog} className="question" aria-labelledby={title} onClose={onClose}>
      <h2 id={title}>{words.directions.ask}</h2>
      <div className="choices">
        {APPS.map((app) => (
          <a
            key={app}
            className="button"
            href={directionsTo(app, point)}
            target="_blank"
            rel="noopener noreferrer"
            onClick={() => {
              if (remember) settings.set({ directions: app })
              dialog.current?.close()
            }}
          >
            {words.directions.apps[app]}
          </a>
        ))}
      </div>
      <label>
        <input type="checkbox" checked={remember} onChange={(event) => setRemember(event.target.checked)} />
        <span>{words.directions.remember}</span>
      </label>
      <button type="button" className="close" onClick={() => dialog.current?.close()}>
        {words.directions.cancel}
      </button>
    </dialog>
  )
}
