// What a screen reader should say although the focus does not move, such as "8 new places".
export interface Announcement {
  text: string
  number: number
}

let latest: Announcement = { text: '', number: 0 }
const listeners = new Set<() => void>()

export function announce(text: string): void {
  // The number tells two announcements with the same words apart.
  latest = { text, number: latest.number + 1 }
  listeners.forEach((listener) => listener())
}

export function subscribe(listener: () => void): () => void {
  listeners.add(listener)
  return () => listeners.delete(listener)
}

export const latestAnnouncement = () => latest
