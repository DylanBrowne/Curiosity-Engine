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

export function announce(text: string): void {
  // The number tells two announcements with the same words apart.
  count += 1
  said = [...said, { text, number: count }].slice(-KEPT)
  listeners.forEach((listener) => listener())
}

export function subscribe(listener: () => void): () => void {
  listeners.add(listener)
  return () => listeners.delete(listener)
}

export const announcements = () => said
