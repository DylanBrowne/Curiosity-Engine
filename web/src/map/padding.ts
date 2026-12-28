// The arithmetic of what covers the map. Pure, so that it can be tested without one.
import type { Section } from '../geo.ts'
import type { PaddingOptions } from './create.ts'
import type { Reach } from './Shore.tsx'

// Half a marker and a little air, so that one at the edge of the free part is clear of what covers.
const MARKER_ROOM = 22
// Of the map, this much stays free however large the covered sides are.
const ALWAYS_FREE = 80

/** What the shore, the buttons and the credit cover: the values of the picked look. */
export function covered(lying: boolean, width: number, windowWidth: number, shore: Reach): PaddingOptions {
  if (lying) return { top: 46, bottom: Math.max(214, shore.foot + 82), left: 34, right: 74 }
  const wide = windowWidth > 1700
  const padding = {
    top: 86,
    bottom: windowWidth < 1430 ? 140 : 104,
    left: Math.max(wide ? 220 : 246, shore.widest + MARKER_ROOM),
    right: wide ? 180 : 134,
  }
  // On a small map these would leave hardly any of it. Then only what is really covered counts.
  if (width - padding.left - padding.right >= 320) return padding
  return { ...padding, left: shore.widest + MARKER_ROOM, right: 80 }
}

/** Two opposite sides, made smaller if the map has no room for them. */
function room(first: number, second: number, size: number): [number, number] {
  const most = Math.max(0, size - ALWAYS_FREE)
  const share = first + second > most ? most / (first + second) : 1
  return [first * share, second * share]
}

/** The padding as it fits into a map of this size. */
export function free(padding: PaddingOptions, width: number, height: number) {
  const [left, right] = room(padding.left ?? 0, padding.right ?? 0, width)
  const [top, bottom] = room(padding.top ?? 0, padding.bottom ?? 0, height)
  return { top, bottom, left, right }
}

const within = (value: number, limit: number) => Math.min(Math.max(value, -limit), limit)

/** The section without what reaches beyond the earth. */
export function onEarth(s: Section): Section {
  return { west: within(s.west, 180), south: within(s.south, 90), east: within(s.east, 180), north: within(s.north, 90) }
}
