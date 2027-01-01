import { useEffect, useId, useRef, useState } from 'react'
import { forgetPosition, usePermission } from '../explore/locate.ts'
import { sets } from '../explore/sets.ts'
import { announce } from '../frame/announce.ts'
import { useHeading } from '../frame/useHeading.ts'
import { pages } from '../item/pages.ts'
import { Choice } from '../parts/Choice.tsx'
import { words } from '../words.ts'
import { settings, useSettings } from './settings.ts'
import '../parts/Dialog.css'
import './SettingsPage.css'

const say = words.settings

export function SettingsPage() {
  const heading = useHeading(say.heading)
  const chosen = useSettings()
  const permission = usePermission()
  // What "Always" still waits for. Without a word it would seem to work.
  const missing =
    permission === null || permission === 'granted'
      ? undefined
      : permission === 'denied' ? words.places.denied : say.location.notAllowedYet

  return (
    <article className="settings">
      <h1 ref={heading} tabIndex={-1}>
        {say.heading}
      </h1>
      <div className="parts">
        <section className="part">
          <h2>{say.display}</h2>
          <Choice
            title={say.appearance.title}
            note={say.appearance.note}
            choices={[['dark', say.appearance.dark], ['light', say.appearance.light], ['system', say.sameAsDevice]]}
            chosen={chosen.appearance}
            onChoose={(appearance) => settings.set({ appearance })}
          />
          <Choice
            title={say.textSize.title}
            note={say.textSize.note}
            choices={[['normal', say.textSize.normal], ['large', say.textSize.large], ['larger', say.textSize.larger]]}
            chosen={chosen.text}
            onChoose={(size) => settings.set({ text: size })}
          />
          <Choice
            title={say.contrast.title}
            note={say.contrast.note}
            choices={[['on', say.on], ['off', say.off], ['system', say.sameAsDevice]]}
            chosen={chosen.contrast}
            onChoose={(contrast) => settings.set({ contrast })}
          />
          <Choice
            title={say.motion.title}
            note={say.motion.note}
            choices={[['less', say.on], ['full', say.off], ['system', say.sameAsDevice]]}
            chosen={chosen.motion}
            onChoose={(motion) => settings.set({ motion })}
          />
        </section>
        <section className="part">
          <h2>{say.goingPlaces}</h2>
          <Choice
            title={say.location.title}
            note={say.location.note}
            choices={[['always', say.location.always], ['ask', say.location.ask], ['never', say.location.never]]}
            chosen={chosen.location}
            onChoose={(location) => {
              settings.set({ location })
              if (location === 'always' && missing) announce(missing)
            }}
            then={chosen.location === 'always' ? missing : undefined}
          />
          <Choice
            title={say.directions.title}
            note={say.directions.note}
            choices={[['ask', say.directions.ask], ['google', say.directions.google], ['apple', say.directions.apple], ['waze', say.directions.waze]]}
            chosen={chosen.directions}
            onChoose={(directions) => settings.set({ directions })}
          />
          <Choice
            title={say.distances.title}
            note={say.distances.note}
            choices={[['mi', say.distances.mi], ['km', say.distances.km]]}
            chosen={chosen.distances}
            onChoose={(distances) => settings.set({ distances })}
          />
          <StartOver />
        </section>
      </div>
    </article>
  )
}

/** Puts everything back as it was at first, once the reader has said yes. */
function StartOver() {
  const [asking, setAsking] = useState(false)
  const opener = useRef<HTMLButtonElement>(null)
  const closed = useRef(false)
  const note = useId()

  useEffect(() => {
    if (asking || !closed.current) return
    closed.current = false
    opener.current?.focus()
  }, [asking])

  function reset() {
    settings.reset()
    sets.clear()
    pages.clear()
    forgetPosition()
  }

  return (
    <div className="option">
      <div className="about">
        <p>{say.reset.title}</p>
        <p className="small" id={note}>{say.reset.note}</p>
      </div>
      <button ref={opener} type="button" className="button" aria-describedby={note} onClick={() => setAsking(true)}>
        {say.reset.button}
      </button>
      {asking && (
        <Confirm
          onYes={reset}
          onClose={(yes) => {
            closed.current = true
            setAsking(false)
            // Only now: while the dialog is open, a screen reader hears nothing outside it.
            if (yes) announce(say.reset.done)
          }}
        />
      )}
    </div>
  )
}

function Confirm({ onYes, onClose }: { onYes: () => void; onClose: (yes: boolean) => void }) {
  const dialog = useRef<HTMLDialogElement>(null)
  const cancel = useRef<HTMLButtonElement>(null)
  const yes = useRef(false)
  const title = useId()
  const what = useId()

  useEffect(() => {
    if (!dialog.current || dialog.current.open) return
    dialog.current.showModal()
    // Not on the button that resets: a second press of Enter must change nothing.
    cancel.current?.focus()
  }, [])

  return (
    <dialog ref={dialog} className="question" aria-labelledby={title} aria-describedby={what} onClose={() => onClose(yes.current)}>
      <h2 id={title}>{say.reset.ask}</h2>
      <p id={what}>{say.reset.what}</p>
      <div className="choices">
        <button
          type="button"
          className="button button-main"
          onClick={() => {
            yes.current = true
            onYes()
            dialog.current?.close()
          }}
        >
          {say.reset.button}
        </button>
        <button ref={cancel} type="button" className="button" onClick={() => dialog.current?.close()}>
          {say.reset.cancel}
        </button>
      </div>
    </dialog>
  )
}
