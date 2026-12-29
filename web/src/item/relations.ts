// What the links and trails of a page say, put in the order in which the page shows it.
import type { Link, Source, Trail } from '../api/client.ts'
import { words } from '../words.ts'

type Ways = { out: string; in: string }

// Both come from outside, so only a table's own entries count.
const entry = (table: Record<string, Partial<Ways>>, relation: string, direction: string) =>
  Object.hasOwn(table, relation) && (direction === 'out' || direction === 'in') ? table[relation]?.[direction] : undefined

/** A relation the app does not know says "Connected with", so that a new one in the API breaks nothing. */
export const relationWord = (relation: string, direction: string): string =>
  entry(words.relations, relation, direction) ?? words.unknownRelation

/** What a step says that leads the same way back. */
export const alsoWord = (relation: string, direction: string): string =>
  entry(words.trail.also, relation, direction) ?? relationWord(relation, direction)

/** What a further step says, after a comma. */
export const laterWord = (relation: string, direction: string): string =>
  entry(words.trail.later, relation, direction) ?? relationWord(relation, direction).toLowerCase()

const wordOf = (link: Link) => relationWord(link.relation, link.direction)

/** What trails go on to from the link they start with. */
export type Line = {
  /** The second step says what the first one says, the other way round. */
  also: boolean
  /** The steps between the first and the last, the same for all trails of the line. */
  way: Link[]
  /** The last steps, which all say the same. */
  ends: [Link, ...Link[]]
}

/** A link of the page, or the start of trails that is no link of the page, with what lies beyond. */
export type Row = { first: Link; lines: Line[] }

export type Term = { word: string; rows: Row[] }

const same = (one: Link, other: Link) =>
  one.relation === other.relation && one.direction === other.direction && one.item.qid === other.item.qid

/** A line of two steps says nothing new with an end that a longer line passes through, so that end goes. */
function unrepeated(lines: Line[]): Line[] {
  const passed = lines.flatMap((line) => line.way[0] ?? [])
  return lines.flatMap((line) => {
    if (line.way.length > 0) return [line]
    const [end, ...ends] = line.ends.filter((end) => !passed.some((step) => same(step, end)))
    return end ? [{ ...line, ends: [end, ...ends] }] : []
  })
}

const turned = (first: Link, second: Link) =>
  first.relation === second.relation &&
  ((first.direction === 'out' && second.direction === 'in') || (first.direction === 'in' && second.direction === 'out'))

/** The links and trails under their words, in the order in which the words first come. */
export function connections(links: Link[], trails: Trail[]): Term[] {
  const terms = new Map<string, Map<string, { first: Link; lines: Map<string, Line> }>>()

  function rowOf(first: Link) {
    const word = wordOf(first)
    const rows = terms.get(word) ?? new Map<string, { first: Link; lines: Map<string, Line> }>()
    terms.set(word, rows)
    const row = rows.get(first.item.qid) ?? { first, lines: new Map<string, Line>() }
    rows.set(first.item.qid, row)
    return row
  }

  links.forEach(rowOf)

  for (const { steps } of trails) {
    const [first, ...rest] = steps
    const second = rest[0]
    const last = rest.at(-1)
    if (!first || !second || !last) continue
    const way = rest.slice(0, -1)
    const also = turned(first, second)
    const key = JSON.stringify([also, way.map((step) => [step.relation, step.direction, step.item.qid]), wordOf(last)])
    const { lines } = rowOf(first)
    const line = lines.get(key)
    if (!line) lines.set(key, { also, way, ends: [last] })
    else if (!line.ends.some((end) => end.item.qid === last.item.qid)) line.ends.push(last)
  }

  return [...terms].map(([word, rows]) => ({
    word,
    rows: [...rows.values()].map(({ first, lines }) => ({ first, lines: unrepeated([...lines.values()]) })),
  }))
}

/** The links of the page and the steps of the trails that it shows, which are those of two steps or more. */
const shownSteps = (links: Link[], trails: Trail[]) => [...links, ...trails.flatMap((trail) => (trail.steps.length < 2 ? [] : trail.steps))]

export const fromWikidata = (links: Link[], trails: Trail[]) => shownSteps(links, trails).some((step) => step.source.name === 'Wikidata')

export type Credited = { key: string; label: string; source: Source }

/**
 * The links and trail steps that are not from Wikidata, by the name of their source. Each item stands
 * once for each address: many items can share one, as all sessions at a place do. Wikidata has its own
 * line at the end of the page.
 */
export function otherSources(links: Link[], trails: Trail[]): [string, Credited[]][] {
  const seen = new Set<string>()
  const sources = new Map<string, Credited[]>()
  for (const { item, source } of shownSteps(links, trails)) {
    const key = `${item.qid} ${source.url}`
    if (source.name === 'Wikidata' || seen.has(key)) continue
    seen.add(key)
    const entries = sources.get(source.name) ?? []
    sources.set(source.name, [...entries, { key, label: item.label, source }])
  }
  return [...sources]
}
