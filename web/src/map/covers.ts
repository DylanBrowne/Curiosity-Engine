// Reads from the page what lies on a map. Both maps have their buttons and credit beside the map's
// box or in it, so they are looked for in the element around both.
import { reaches, type Covers } from './padding.ts'

const BESIDE = '.zoom'
const CREDIT = '.map-credit'
// Of the controls only the buttons: a message must not move the map.
const BUTTONS = '.controls > button'

/** The elements that cover the map in `stage`, so that their sizes can be followed. */
export const coversIn = (stage: Element) => [...stage.querySelectorAll(`${BESIDE}, ${CREDIT}, ${BUTTONS}`)]

export function measure(map: Element, stage: Element): { covers: Covers; rem: number } {
  const boxes = (selector: string) => [...stage.querySelectorAll(selector)].map((one) => one.getBoundingClientRect())
  // A message can lift a button onto a line above it. The button counts as standing at the foot of
  // its controls, where it is when it is alone.
  const buttons = [...stage.querySelectorAll(BUTTONS)].map((button) => {
    const { left, width, height } = button.getBoundingClientRect()
    const foot = button.parentElement!.getBoundingClientRect().bottom
    return new DOMRect(left, foot - height, width, height)
  })
  return {
    covers: reaches(map.getBoundingClientRect(), boxes(BESIDE), [...boxes(CREDIT), ...buttons]),
    // The size of the text of the reader, which signs, buttons and credit are sized in.
    rem: parseFloat(getComputedStyle(document.documentElement).fontSize) || 16,
  }
}
