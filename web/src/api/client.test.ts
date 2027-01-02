import { afterEach, describe, expect, test, vi } from 'vitest'
import { DOWNTOWN, around } from '../geo.ts'
import { ApiError, getNearby, getPage, getPlaces, getPositions } from './client.ts'

afterEach(() => {
  vi.useRealTimers()
})

type Fetch = (address: string, init?: RequestInit) => Promise<Response>

function standIn(answer: Fetch) {
  const fetch = vi.fn(answer)
  vi.stubGlobal('fetch', fetch)
  return fetch
}

const json = (body: unknown, status = 200) => () =>
  Promise.resolve(new Response(JSON.stringify(body), { status }))

/** Never answers. Like the real fetch, it only ends when its signal is aborted. */
const silent: Fetch = (_address, init) =>
  new Promise((_resolve, reject) => {
    const signal = init?.signal
    signal?.addEventListener('abort', () => reject(signal.reason))
  })

/** The status and headers come, the body never does. */
const headersOnly: Fetch = (_address, init) => {
  const body = new ReadableStream({
    start(controller) {
      const signal = init?.signal
      signal?.addEventListener('abort', () => controller.error(signal.reason))
    },
  })
  return Promise.resolve(new Response(body))
}

const failsAs = (kind: ApiError['kind']) => expect.objectContaining({ name: 'ApiError', kind })

describe('addresses', () => {
  test('sidesGoOutTogether', async () => {
    const answer = { places: [], total: 0, remaining: 0 }
    const fetch = standIn(json(answer))

    await expect(getPlaces({ section: around(DOWNTOWN), exclude: ['Q1', 'Q2'] })).resolves.toEqual(answer)

    expect(fetch.mock.calls[0]?.[0]).toBe(
      '/api/v1/suggestions?west=-122.469&south=47.518&east=-122.201&north=47.698&exclude=Q1,Q2',
    )
  })

  // The position is in the middle of the sides, so no caller can send them unrounded.
  test('sides are rounded outward before they leave', async () => {
    const fetch = standIn(json({}))

    await getPlaces({ section: { west: -122.40012, south: 47.50019, east: -122.20011, north: 47.70012 } })

    expect(fetch.mock.calls[0]?.[0]).toBe('/api/v1/suggestions?west=-122.401&south=47.5&east=-122.2&north=47.701')
  })

  test('all positions are asked for without a word about where the reader looks', async () => {
    const answer = { places: [{ qid: 'Q1', lat: 47.6, lon: -122.3 }] }
    const fetch = standIn(json(answer))

    await expect(getPositions()).resolves.toEqual(answer)

    expect(fetch.mock.calls.map((call) => call[0])).toEqual(['/api/v1/suggestions/positions'])
  })

  test('what is empty or missing is left out', async () => {
    const fetch = standIn(json({}))

    await getPlaces({})
    await getPlaces({ include: '', exclude: [] })
    await getPlaces({ include: 'Q5' })
    await getNearby('Q5', [])

    expect(fetch.mock.calls.map((call) => call[0])).toEqual([
      '/api/v1/suggestions',
      '/api/v1/suggestions',
      '/api/v1/suggestions?include=Q5',
      '/api/v1/items/Q5/nearby',
    ])
  })

  test('a page and its places nearby', async () => {
    const fetch = standIn(json({}))

    await getPage('Q5317')
    await getNearby('Q5317', ['Q1', 'Q2'])

    expect(fetch.mock.calls.map((call) => call[0])).toEqual([
      '/api/v1/items/Q5317',
      '/api/v1/items/Q5317/nearby?exclude=Q1,Q2',
    ])
  })

  // The ID of a page comes from the address bar, and "." or ".." would ask another address.
  test.each(['', '.', '..', 'Q', 'q1', 'Q1a', ' Q1', 'Q1/nearby?x=1'])(
    'what is not Q and digits is not found and never asked: "%s"',
    async (qid) => {
      const fetch = standIn(json({}))

      await expect(getPage(qid)).rejects.toEqual(failsAs('notFound'))
      await expect(getNearby(qid, [])).rejects.toEqual(failsAs('notFound'))

      expect(fetch).not.toHaveBeenCalled()
    },
  )
})

describe('failures', () => {
  test('notFoundIs404', async () => {
    standIn(json({ status: 404 }, 404))

    await expect(getPage('Q1')).rejects.toEqual(failsAs('notFound'))
  })

  test('unavailableIs503', async () => {
    standIn(json({ status: 503 }, 503))

    await expect(getPage('Q1')).rejects.toEqual(failsAs('unavailable'))
  })

  test('noAnswerIsUnavailable', async () => {
    standIn(() => Promise.reject(new TypeError('Failed to fetch')))

    await expect(getPage('Q1')).rejects.toEqual(failsAs('unavailable'))
  })

  test('a body that breaks off is unavailable', async () => {
    const body = new ReadableStream({ start: (controller) => controller.error(new TypeError('lost')) })
    standIn(() => Promise.resolve(new Response(body)))

    await expect(getPage('Q1')).rejects.toEqual(failsAs('unavailable'))
  })

  test.each([
    ['silence', silent],
    ['a body that never ends', headersOnly],
  ])('givesUpAfterTenSeconds: %s', async (_case, answer) => {
    vi.useFakeTimers()
    standIn(answer)
    const settled = vi.fn()
    const request = getPage('Q1').catch((error: unknown) => {
      settled()
      return error
    })

    await vi.advanceTimersByTimeAsync(9_999)
    expect(settled).not.toHaveBeenCalled()
    await vi.advanceTimersByTimeAsync(1)

    await expect(request).resolves.toEqual(failsAs('unavailable'))
    expect(vi.getTimerCount()).toBe(0)
  })

  test('noJsonIsFailed', async () => {
    standIn(() => Promise.resolve(new Response('<!doctype html>')))

    await expect(getPage('Q1')).rejects.toEqual(failsAs('failed'))
  })

  test.each([400, 500])('anythingElseIsFailed: %i', async (status) => {
    standIn(json({ status }, status))

    await expect(getPage('Q1')).rejects.toEqual(failsAs('failed'))
  })

  test('an error never says where the reader is', async () => {
    standIn(() => Promise.reject(new TypeError('Failed to fetch /api/v1/suggestions?west=-122.469')))

    const error: unknown = await getPlaces({ section: around(DOWNTOWN) }).catch((caught: unknown) => caught)

    expect(error).toBeInstanceOf(ApiError)
    expect(error).not.toHaveProperty('cause')
    expect(String(error)).not.toMatch(/122|47\./)
  })
})

describe('a canceled request', () => {
  test.each([
    ['silence', silent],
    ['a body that never ends', headersOnly],
  ])('aCanceledRequestIsNoApiError: %s', async (_case, answer) => {
    vi.useFakeTimers()
    standIn(answer)
    const caller = new AbortController()
    const request = getPage('Q1', caller.signal).catch((error: unknown) => error)
    await vi.advanceTimersByTimeAsync(0)

    caller.abort()

    const error = await request
    expect(error).toBe(caller.signal.reason)
    expect(error).toHaveProperty('name', 'AbortError')
    expect(vi.getTimerCount()).toBe(0)
  })

  test('is not sent if it was canceled before', async () => {
    const fetch = standIn(silent)

    await expect(getPage('Q1', AbortSignal.abort())).rejects.toHaveProperty('name', 'AbortError')

    expect(fetch).not.toHaveBeenCalled()
  })

  test('an answered request leaves no timer behind', async () => {
    vi.useFakeTimers()
    standIn(json({}))

    await getPage('Q1')

    expect(vi.getTimerCount()).toBe(0)
  })
})
