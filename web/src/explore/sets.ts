// The sets of places of this tab, so that going back needs no request, and which places were shown,
// so that they do not come again. Held in memory too: the storage may be full or forbidden.
import type { PlaceCard } from '../api/client.ts'
import { contains, outward, type Point, type Section } from '../geo.ts'
import { read, write } from '../storage.ts'

export type Size = { width: number; height: number }
// `size` is that of the map's box when it was stored, `moved` whether the reader moved the map.
export type View = { center: Point; zoom: number; size?: Size; moved?: boolean }
// The sentence that came with a set: about its places, or about where it is.
const NOTICES = ['last', 'startedOver', 'opensHere', 'notLocated', 'notAllowed', 'notSharedAtOpening', 'askAgain', 'nothingAround'] as const
export type Notice = (typeof NOTICES)[number] | null
export type PlaceSet = {
  id: string
  places: PlaceCard[]
  selected: string
  /** The place of a dot, as long as it is the chosen one. */
  beside?: PlaceCard
  section: Section | null
  view: View | null
  notice: Notice
  /** What is said about the places too, where the notice is about something else. */
  also?: Notice
  /** The set around the reader: the map goes to it. */
  around?: boolean
}

/** The places of a set that have a sign on the map: those with a number, then the one of a dot. */
export const onMap = ({ places, beside }: PlaceSet): PlaceCard[] => (beside ? [...places, beside] : places)
export const chosenIn = (set: PlaceSet): PlaceCard | null => onMap(set).find((place) => place.qid === set.selected) ?? null

const KEY = 'curiosity.sets.1'
const MOST_SETS = 20
// The API takes no more IDs to leave out.
const MOST_SHOWN = 400

// With its position, so that one section can start over without the others.
type Shown = { qid: string; at: Point }
// `last` is the ID of the set that was on the screen last. Older data does not have it.
type Stored = { sets: PlaceSet[]; shown: Shown[]; last?: string }

type Check = (value: unknown) => boolean

const text: Check = (value) => typeof value === 'string'
const number: Check = (value) => typeof value === 'number'
const orNull = (check: Check): Check => (value) => value === null || check(value)
// What older data does not have yet.
const orMissing = (check: Check): Check => (value) => value === undefined || check(value)
const listOf = (check: Check): Check => (value) => Array.isArray(value) && value.every(check)
const shape = (fields: Record<string, Check>): Check => (value) => {
  if (typeof value !== 'object' || value === null) return false
  const found = new Map<string, unknown>(Object.entries(value))
  return Object.entries(fields).every(([name, check]) => check(found.get(name)))
}

// Only what the screens read is checked. Anything else in older data does no harm.
const point = shape({ lat: number, lon: number })
const source = shape({ name: text, url: text })
const licensed = shape({ name: text, url: text, license: text, licenseUrl: orNull(text) })
const card = shape({
  qid: text,
  label: text,
  description: orNull(text),
  location: point,
  hook: orNull(shape({ kind: text, text, source: licensed })),
  image: orNull(shape({ artist: orNull(text), credit: orNull(text), thumbUrl: text, source: licensed })),
  source,
})
const placeSet = shape({
  id: text,
  places: listOf(card),
  selected: text,
  beside: orMissing(card),
  section: orNull(shape({ west: number, south: number, east: number, north: number })),
  view: orNull(
    shape({
      center: point,
      zoom: number,
      size: orMissing(shape({ width: number, height: number })),
      moved: orMissing((value) => typeof value === 'boolean'),
    }),
  ),
  notice: orNull((value) => NOTICES.some((notice) => notice === value)),
  also: orMissing(orNull((value) => NOTICES.some((notice) => notice === value))),
  around: orMissing((value) => typeof value === 'boolean'),
})
const stored = shape({ sets: listOf(placeSet), shown: listOf(shape({ qid: text, at: point })), last: orMissing(text) })
const isStored = (value: unknown): value is Stored => stored(value)

let held: Stored | undefined

const all = () => (held ??= read('session', KEY, isStored) ?? { sets: [], shown: [] })

function keep(next: Stored): void {
  held = next
  write('session', KEY, next)
}

function outside(section: Section | null): Shown[] {
  if (!section) return []
  // The API is asked for the section rounded outward, so a place in that margin belongs to it.
  const asked = outward(section)
  return all().shown.filter((one) => !contains(asked, one.at))
}

const change = (id: string, part: Partial<PlaceSet>) =>
  keep({ ...all(), sets: all().sets.map((set) => (set.id === id ? { ...set, ...part } : set)) })

export const sets = {
  get: (id: string) => all().sets.find((set) => set.id === id) ?? null,
  /** The set that was on the screen last, or the newest if that one is gone. */
  lastShown: () => all().sets.find((set) => set.id === all().last) ?? all().sets.at(-1) ?? null,
  see(id: string) {
    if (all().last !== id) keep({ ...all(), last: id })
  },
  add(set: PlaceSet) {
    const again = new Set(set.places.map((place) => place.qid))
    const shown = [
      ...all().shown.filter((one) => !again.has(one.qid)),
      ...set.places.map((place) => ({ qid: place.qid, at: { lat: place.location.lat, lon: place.location.lon } })),
    ]
    keep({ sets: [...all().sets, set].slice(-MOST_SETS), shown: shown.slice(-MOST_SHOWN), last: set.id })
  },
  select(id: string, qid: string) {
    const beside = sets.get(id)?.beside
    change(id, { selected: qid, beside: beside?.qid === qid ? beside : undefined })
  },
  /** Chooses a place that is none of the set's. It was shown then, so it does not come again at once. */
  preview(id: string, place: PlaceCard) {
    change(id, { selected: place.qid, beside: place })
    const { lat, lon } = place.location
    const others = all().shown.filter((one) => one.qid !== place.qid)
    keep({ ...all(), shown: [...others, { qid: place.qid, at: { lat, lon } }].slice(-MOST_SHOWN) })
  },
  look: (id: string, view: View) => change(id, { view }),
  /** The IDs of the places that were shown, the newest last. */
  shown: () => all().shown.map((one) => one.qid),
  /** What `forgetIn` would keep. */
  shownOutside: (section: Section | null) => outside(section).map((one) => one.qid),
  forgetIn: (section: Section | null) => keep({ ...all(), shown: outside(section) }),
  clear: () => keep({ sets: [], shown: [] }),
}
