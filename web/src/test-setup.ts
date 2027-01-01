import { cleanup } from '@testing-library/react'
import { afterEach, beforeEach, expect, vi } from 'vitest'
import { hangUpAll } from './test-open-requests.ts'

// Tests never use the network. A request that no stand-in answers is kept, so the test fails
// even if the app catches the error.
const unanswered: string[] = []

// MapLibre does not run in jsdom. This map never gets ready, unless a test gives it a stand-in.
vi.mock('./map/create.ts', () => ({ createMap: vi.fn(() => new Promise(() => {})) }))

beforeEach(() => {
  vi.stubGlobal('fetch', (request: RequestInfo | URL) => {
    const address = request instanceof Request ? request.url : String(request)
    unanswered.push(address)
    return Promise.reject(new Error(`No stand-in for ${address}`))
  })
  // jsdom has no media queries. A wide screen without preferences.
  vi.stubGlobal('matchMedia', () => ({ matches: false, addEventListener: () => undefined, removeEventListener: () => undefined }))
  // jsdom cannot scroll and complains each time the router tries to.
  vi.stubGlobal('scrollTo', () => undefined)
  Element.prototype.scrollIntoView = () => undefined
  // jsdom knows the dialog element, but cannot open one. Escape and where the focus goes back to are
  // the browser's part: this only does what the app can hear of it.
  HTMLDialogElement.prototype.showModal = function () {
    this.open = true
    this.addEventListener('keydown', (event) => {
      if (event.key === 'Escape') this.close()
    })
    this.querySelector<HTMLElement>('a, button, input')?.focus()
  }
  HTMLDialogElement.prototype.close = function () {
    if (!this.open) return
    this.open = false
    this.dispatchEvent(new Event('close'))
  }
  // jsdom lays out nothing, so no size ever changes.
  vi.stubGlobal('ResizeObserver', class {
    observe() {}
    disconnect() {}
  })
})

afterEach(() => {
  cleanup()
  // After the screen is gone, so that nothing is told of it.
  hangUpAll()
  vi.unstubAllGlobals()
  expect(unanswered.splice(0), 'requests without a stand-in').toEqual([])
})
