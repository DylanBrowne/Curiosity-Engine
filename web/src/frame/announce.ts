// What a screen reader should say although the focus does not move, such as "8 new places".
export interface Announcement {
  text: string
  number: number
}

// The last few, so that one that comes right after another does not take its place before it was read.
const KEPT = 3

let said: readonly Announcement[] = []
let count = 0
const listeners = new Set<() => void>()
// For each sign of loading, the number of the last result that made it needless.
const needless = new Map<string, number>()

/**
 * `over` names the signs of loading that this is the result of: none of them speaks after it, also if
 * the screen has not taken it away yet.
 */
export function announce(text: string, ...over: string[]): void {
  // The number tells two announcements with the same words apart.
  count += 1
  over.forEach((sign) => needless.set(sign, count))
  said = [...said, { text, number: count }].slice(-KEPT)
  listeners.forEach((listener) => listener())
}

export function subscribe(listener: () => void): () => void {
  listeners.add(listener)
  return () => listeners.delete(listener)
}

export const announcements = () => said

/** The number of the last announcement, for a sign of loading that starts now. */
export const soFar = () => count

/** Whether the result of this sign has been said since then. */
export const overtaken = (sign: string, since: number) => (needless.get(sign) ?? 0) > since
