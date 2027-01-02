// Keeps the focus on Explore when the screen takes away what had it: an answer replaces a button, another
// tab ends a request, a phone is turned. Without this the focus would be nowhere, and the next Tab
// would start at the top of the page.
import { useLayoutEffect, useRef, type FocusEvent } from 'react'

/**
 * `below` says whether the messages stand below the map. Put `onScreen` on the element around the
 * screen, which has one h1. Call `answerCame` when an answer is there and not yet on the screen.
 */
export function useKeptFocus(below: boolean) {
  const root = useRef<HTMLDivElement>(null)
  // What had the focus when an answer came: it matters only once the screen shows the result.
  const atAnswer = useRef<Element | null>(null)
  // What on this screen had the focus last.
  const last = useRef<Element | null>(null)
  const wereBelow = useRef(below)

  useLayoutEffect(() => {
    // A button that was taken away would leave the focus nowhere.
    if (atAnswer.current && !atAnswer.current.isConnected) root.current?.querySelector('h1')?.focus()
    atAnswer.current = null
  })

  // What had the focus can be taken away, as "Try again" is by "Never" in another tab: the focus
  // must not be left nowhere. A phone turned, or a page zoomed, takes the messages from the map to
  // below it or back, where their buttons are made anew.
  useLayoutEffect(() => {
    const moved = wereBelow.current !== below
    wereBelow.current = below
    const lost = last.current && !last.current.isConnected && document.activeElement === document.body
    if (!lost) return
    const again = moved ? root.current?.querySelector<HTMLElement>('.trouble button') : null
    const next = again ?? root.current?.querySelector('h1')
    next?.focus({ preventScroll: true })
  })

  return {
    answerCame() {
      atAnswer.current = document.activeElement
    },
    onScreen: {
      ref: root,
      onFocus(event: FocusEvent) {
        last.current = event.target
      },
      onBlur(event: FocusEvent) {
        // The reader has put the focus nowhere, or outside this screen, as on the menu. Neither is
        // said when the screen takes the element away.
        const to = event.relatedTarget
        if (to ? !event.currentTarget.contains(to) : document.activeElement !== event.target) last.current = null
      },
    },
  }
}
