// Reads from the page what lies on a map. Both maps have their buttons and credit beside the map's
// box or in it, so they are looked for in the element around both.
import { reaches, type Covers } from './padding.ts'

const BESIDE = '.zoom'
const CREDIT = '.map-credit'
// Stands at the top, where the map keeps more room than it takes, unless the text is large.
const SWITCH = '.stage > .all-places'
// Of the controls only the buttons, with what always stands beside them: a message must not move the map.
const OFFERS = '.controls > .offers'

/** The elements that cover the map in `stage`, so that their sizes can be followed. */
export const coversIn = (stage: Element) => [...stage.querySelectorAll(`${BESIDE}, ${CREDIT}, ${SWITCH}, ${OFFERS}`)]

export function measure(map: Element, stage: Element): { covers: Covers; rem: number } {
  const boxes = (selector: string) => [...stage.querySelectorAll(selector)].map((one) => one.getBoundingClientRect())
  // A message can lift the buttons onto a line above it. They count as standing at the foot of their
  // controls, where they are when they are alone, with all their rows.
  const offers = [...stage.querySelectorAll(OFFERS)].map((group) => {
    const { left, width, height } = group.getBoundingClientRect()
    const foot = group.parentElement!.getBoundingClientRect().bottom
    return new DOMRect(left, foot - height, width, height)
  })
  return {
    covers: reaches(map.getBoundingClientRect(), boxes(BESIDE), boxes(`${CREDIT}, ${SWITCH}`), offers),
    // The size of the text of the reader, which signs, buttons and credit are sized in.
    rem: parseFloat(getComputedStyle(document.documentElement).fontSize) || 16,
  }
}
