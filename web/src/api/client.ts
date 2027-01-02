// The only place that asks the API. Every failure but a canceled request comes out as an ApiError.
import { outward, type Section } from '../geo.ts'
import type { components } from './schema.d.ts'

type Schemas = components['schemas']
export type Address = Schemas['Address']
export type Book = Schemas['Book']
export type Hook = Schemas['Hook']
export type Image = Schemas['Image']
export type Link = Schemas['Link']
export type Location = Schemas['Location']
export type Moment = Schemas['Moment']
export type NearbyPlaces = Schemas['NearbyPlaces']
export type Neighbor = Schemas['Neighbor']
export type Page = Schemas['Page']
export type PlaceCard = Schemas['PlaceCard']
export type PlacePosition = Schemas['PlacePosition']
export type PlacePositions = Schemas['PlacePositions']
export type Places = Schemas['Places']
export type SmallItem = Schemas['SmallItem']
export type Source = Schemas['Source']
export type Summary = Schemas['Summary']
export type Trail = Schemas['Trail']
export type Visit = Schemas['Visit']

const GIVE_UP_AFTER_MS = 10_000

/** Holds only the kind: the address of a request tells where the reader is, so it is never repeated. */
export class ApiError extends Error {
  override readonly name = 'ApiError'
  readonly kind: 'notFound' | 'unavailable' | 'failed'

  constructor(kind: ApiError['kind']) {
    super(kind)
    this.kind = kind
  }
}

export function getPlaces(
  ask: { section?: Section; include?: string; exclude?: string[] },
  signal?: AbortSignal,
): Promise<Places> {
  const query: string[] = []
  if (ask.section) {
    // Rounded here too, so that no caller can send a position by mistake.
    const { west, south, east, north } = outward(ask.section)
    query.push(`west=${west}`, `south=${south}`, `east=${east}`, `north=${north}`)
  }
  if (ask.include) query.push(`include=${encodeURIComponent(ask.include)}`)
  query.push(...excluded(ask.exclude))
  return get<Places>('/suggestions', query, signal)
}

/** Where all suggested places are. It takes no part of the map, so the API does not learn where the reader looks. */
export function getPositions(signal?: AbortSignal): Promise<PlacePositions> {
  return get<PlacePositions>('/suggestions/positions', [], signal)
}

export function getPage(qid: string, signal?: AbortSignal): Promise<Page> {
  return getItem<Page>(qid, '', [], signal)
}

export function getNearby(qid: string, exclude: string[], signal?: AbortSignal): Promise<NearbyPlaces> {
  return getItem<NearbyPlaces>(qid, '/nearby', excluded(exclude), signal)
}

// The ID comes from the address bar. Anything but Q and digits names no item, and "." or ".." would
// even ask another address.
function getItem<T>(qid: string, part: string, query: string[], signal: AbortSignal | undefined): Promise<T> {
  if (!/^Q\d+$/.test(qid)) return Promise.reject(new ApiError('notFound'))
  return get<T>(`/items/${qid}${part}`, query, signal)
}

// The commas stay readable: they separate the IDs.
function excluded(qids: string[] | undefined): string[] {
  return qids?.length ? [`exclude=${qids.map(encodeURIComponent).join(',')}`] : []
}

// The answer is taken to have the type of the API's description, from which the types are made.
async function get<T>(path: string, query: string[], signal: AbortSignal | undefined): Promise<T> {
  signal?.throwIfAborted()

  // One signal for both reasons to stop: the time is up, or the caller no longer wants the answer.
  const stop = new AbortController()
  const timer = setTimeout(() => stop.abort(), GIVE_UP_AFTER_MS)
  const cancel = () => stop.abort(signal?.reason)
  signal?.addEventListener('abort', cancel)

  let status: number
  let body: string
  try {
    const address = `/api/v1${path}${query.length ? `?${query.join('&')}` : ''}`
    const response = await fetch(address, { signal: stop.signal })
    status = response.status
    body = await response.text()
  } catch {
    signal?.throwIfAborted()
    throw new ApiError('unavailable')
  } finally {
    clearTimeout(timer)
    signal?.removeEventListener('abort', cancel)
  }

  if (status === 404) throw new ApiError('notFound')
  if (status === 503) throw new ApiError('unavailable')
  if (status !== 200) throw new ApiError('failed')
  try {
    return JSON.parse(body) as T
  } catch {
    throw new ApiError('failed')
  }
}
