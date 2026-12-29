import { useLayoutEffect, useRef, useState, type ReactNode } from 'react'
import { words } from '../words.ts'
import './Folded.css'

/** A text cut after some lines, with a button to read the rest. The button is only there if something is cut. */
export function Folded({ lines, startOpen = false, onToggle, children }: {
  lines: number
  /** For a text that the reader had unfolded before. */
  startOpen?: boolean
  onToggle?: (open: boolean) => void
  children: ReactNode
}) {
  const body = useRef<HTMLDivElement>(null)
  const [open, setOpen] = useState(startOpen)
  // Taken to be cut until it is measured, which is before the browser paints. Going back scrolls in
  // that same moment, and a page that is for a moment too short would cut the position off.
  const [cut, setCut] = useState(true)

  useLayoutEffect(() => {
    const text = body.current
    // Unfolded, nothing is cut off, and the button has to stay.
    if (!text || open) return
    const measure = () => setCut(text.scrollHeight > text.clientHeight + 1)
    measure()
    const widths = new ResizeObserver(measure)
    widths.observe(text)
    return () => widths.disconnect()
  }, [open, children])

  return (
    <>
      <div
        ref={body}
        className={open ? 'fold open' : 'fold'}
        style={{ WebkitLineClamp: lines }}
        // Whoever reaches a link in the hidden part by keyboard must see where they are.
        onFocus={(event) => {
          const box = event.currentTarget
          // Browsers scroll the box to the link, so that a scrolled box means the same as a link below it.
          const hidden = box.scrollTop > 0 || event.target.getBoundingClientRect().bottom > box.getBoundingClientRect().bottom + 1
          if (cut && hidden) {
            setOpen(true)
            onToggle?.(true)
          }
        }}
      >
        {children}
      </div>
      {cut && (
        <button type="button" className="text-button" aria-expanded={open} onClick={() => {
          setOpen(!open)
          onToggle?.(!open)
        }}>
          {open ? words.fold.less : words.fold.more}
        </button>
      )}
    </>
  )
}
