import { useId } from 'react'
import './Choice.css'

/**
 * A setting with its choices, of which one is chosen. Real radio buttons: they bring the arrow keys,
 * the one stop for Tab and the right words for a screen reader by themselves.
 */
export function Choice<Value extends string>({ title, note, choices, chosen, onChoose, then }: {
  title: string
  note: string
  choices: readonly (readonly [Value, string])[]
  chosen: Value
  onChoose: (value: Value) => void
  /** A sentence below the row, about what was chosen. */
  then?: string
}) {
  const id = useId()
  return (
    <div className="option">
      <div className="about">
        <p id={`${id}title`}>{title}</p>
        <p className="small" id={`${id}note`}>{note}</p>
      </div>
      <div className="choices-row" role="radiogroup" aria-labelledby={`${id}title`} aria-describedby={`${id}note`}>
        {choices.map(([value, label]) => (
          <label key={value}>
            <input
              type="radio"
              name={id}
              checked={value === chosen}
              onChange={() => onChoose(value)}
              // A click on the one that is marked already changes nothing, but it is a choice too.
              onClick={() => {
                if (value === chosen) onChoose(value)
              }}
            />
            <span>{label}</span>
          </label>
        ))}
      </div>
      {then && <p className="small then">{then}</p>}
    </div>
  )
}
