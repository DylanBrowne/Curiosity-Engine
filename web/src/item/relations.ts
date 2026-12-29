// What the links and trails of a page say, put in the order in which the page shows it.
import type { Link, Source, Trail } from '../api/client.ts'
import { words } from '../words.ts'

/** A relation the app does not know says "Connected with", so that a new one in the API breaks nothing. */
export function relationWord(relation: string, direction: string): string {
  const { relations, unknownRelation } = words
  if (!Object.hasOwn(relations, relation) || (direction !== 'out' && direction !== 'in')) return unknownRelation
  return relations[relation as keyof typeof relations][direction]
}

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
    const same = JSON.stringify([also, way.map((step) => [step.relation, step.direction, step.item.qid]), wordOf(last)])
    const { lines } = rowOf(first)
    const line = lines.get(same)
    if (!line) lines.set(same, { also, way, ends: [last] })
    else if (!line.ends.some((end) => end.item.qid === last.item.qid)) line.ends.push(last)
  }

  return [...terms].map(([word, rows]) => ({
    word,
    rows: [...rows.values()].map(({ first, lines }) => ({ first, lines: [...lines.values()] })),
  }))
}

/**
 * The links and trail steps that are not from Wikidata, by the name of their source and each address
 * once. Wikidata has its own line at the end of the page.
 */
export function otherSources(links: Link[], trails: Trail[]): [string, { label: string; source: Source }[]][] {
  const steps = trails.flatMap((trail) => (trail.steps.length < 2 ? [] : trail.steps))
  const seen = new Set<string>()
  const sources = new Map<string, { label: string; source: Source }[]>()
  for (const { item, source } of [...links, ...steps]) {
    if (source.name === 'Wikidata' || seen.has(source.url)) continue
    seen.add(source.url)
    const entries = sources.get(source.name) ?? []
    sources.set(source.name, [...entries, { label: item.label, source }])
  }
  return [...sources]
}
