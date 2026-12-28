import { cleanup } from '@testing-library/react'
import { afterEach, beforeEach, expect, vi } from 'vitest'

// Tests never use the network. A request that no stand-in answers is kept, so the test fails
// even if the app catches the error.
const unanswered: string[] = []

beforeEach(() => {
  vi.stubGlobal('fetch', (request: RequestInfo | URL) => {
    const address = request instanceof Request ? request.url : String(request)
    unanswered.push(address)
    return Promise.reject(new Error(`No stand-in for ${address}`))
  })
  // jsdom cannot scroll and complains each time the router tries to.
  vi.stubGlobal('scrollTo', () => undefined)
  Element.prototype.scrollIntoView = () => undefined
  // jsdom lays out nothing, so no size ever changes.
  vi.stubGlobal('ResizeObserver', class {
    observe() {}
    disconnect() {}
  })
})

afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
  expect(unanswered.splice(0), 'requests without a stand-in').toEqual([])
})
