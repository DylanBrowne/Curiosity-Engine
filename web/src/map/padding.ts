// The arithmetic of what covers the map. Pure, so that it can be tested without one.
import type { Section } from '../geo.ts'
import type { PaddingOptions } from './create.ts'
import type { Reach } from './Shore.tsx'

// Half a marker and a little air, so that one at the edge of the free part is clear of what covers.
const MARKER_ROOM = 22
// Half the largest sign, in rem: it grows with the text of the reader.
const SIGN_HALF = 1.1875
// The look lets a sign beside something that covers reach this far into it, in rem: on a phone the
// small map keeps 72px clear of zoom buttons that reach 62px into it.
const SIGN_BESIDE = 0.625
// Of the map, this much stays free however large the covered sides are.
const ALWAYS_FREE = 80

/** How far what lies on a map reaches into it from an edge, in px: as measured. */
export type Covers = { top: number; bottom: number; right: number }
const NOTHING: Covers = { top: 0, bottom: 0, right: 0 }

type Sides = { top: number; bottom: number; left: number; right: number }

/**
 * The values of a look, made larger where what really covers the map, with the sign that must stay
 * clear of it, needs more. `rem` is the reader's size of text in px.
 */
export function cleared(look: Sides, covers: Covers, rem: number): Sides {
  const sign = SIGN_HALF * rem
  const atLeast = (side: number, needed: number) => Math.max(side, Math.ceil(needed))
  return {
    top: atLeast(look.top, covers.top && covers.top + sign),
    bottom: atLeast(look.bottom, covers.bottom && covers.bottom + sign),
    left: atLeast(look.left, sign),
    right: atLeast(look.right, covers.right && covers.right + SIGN_BESIDE * rem),
  }
}

/** What the shore, the buttons and the credit cover. Never less than the values of the picked look. */
export function covered(lying: boolean, width: number, windowWidth: number, shore: Reach, covers = NOTHING, rem = 16): PaddingOptions {
  if (lying) return cleared({ top: 46, bottom: Math.max(214, shore.foot + 82), left: 34, right: 74 }, covers, rem)
  const wide = windowWidth > 1700
  const pastShore = shore.widest + Math.max(MARKER_ROOM, Math.ceil(SIGN_HALF * rem))
  const padding = cleared(
    { top: 86, bottom: windowWidth < 1430 ? 140 : 104, left: Math.max(wide ? 220 : 246, pastShore), right: wide ? 180 : 134 },
    covers,
    rem,
  )
  // On a small map these would leave hardly any of it. Then only what is really covered counts.
  if (width - padding.left - padding.right >= 320) return padding
  return { ...padding, left: pastShore, right: cleared({ ...padding, right: 80 }, covers, rem).right }
}

type Box = { left: number; top: number; right: number; bottom: number; width: number; height: number }

/**
 * How far things on a map reach into it. `beside` stand at its right side. `across` lie at its top or
 * its foot, whichever they are nearer to, and take that whole side. `atFoot` belong to the foot,
 * however high something under them has lifted them.
 */
export function reaches(map: Box, beside: Box[], across: Box[], atFoot: Box[] = []): Covers {
  const there = (one: Box) => one.width > 0 && one.height > 0
  const covers = { ...NOTHING }
  for (const one of beside.filter(there)) covers.right = Math.max(covers.right, map.right - one.left)
  for (const one of across.filter(there)) {
    if (one.top + one.height / 2 < map.top + map.height / 2) covers.top = Math.max(covers.top, one.bottom - map.top)
    else covers.bottom = Math.max(covers.bottom, map.bottom - one.top)
  }
  for (const one of atFoot.filter(there)) covers.bottom = Math.max(covers.bottom, map.bottom - one.top)
  return covers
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
