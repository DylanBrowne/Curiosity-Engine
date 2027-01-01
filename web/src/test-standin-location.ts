// The browser's location as the tests see it: jsdom has none. The test says what the permission is
// and when a position, or a refusal, comes.
import { act } from '@testing-library/react'
import { vi } from 'vitest'

type Success = (position: { coords: { latitude: number; longitude: number } }) => void
type Failure = (error: { code: number }) => void
type Ask = { success: Success; failure: Failure; options: PositionOptions }

export function locationStandIn(permission: PermissionState | 'unknown' = 'prompt') {
  const asked: Ask[] = []
  const status = Object.assign(new EventTarget(), { state: permission })
  vi.stubGlobal('navigator', {
    language: 'en-US',
    userAgent: 'test',
    platform: 'test',
    geolocation: { getCurrentPosition: (success: Success, failure: Failure, options: PositionOptions) => asked.push({ success, failure, options }) },
    ...(permission === 'unknown' ? {} : { permissions: { query: () => Promise.resolve(status) } }),
  })
  const change = (state: PermissionState) => {
    status.state = state
    status.dispatchEvent(new Event('change'))
  }
  return {
    asked,
    /** The reader answers the browser's question, or changes the permission in its settings. */
    change: (state: PermissionState) => act(async () => change(state)),
    come: (lat: number, lon: number, which = asked.length - 1) =>
      act(async () => asked[which]!.success({ coords: { latitude: lat, longitude: lon } })),
    /** A refusal with code 1 is a block: the permission is then "denied". */
    refuse: (code: 1 | 2 | 3, which = asked.length - 1) =>
      act(async () => {
        if (code === 1) change('denied')
        asked[which]!.failure({ code })
      }),
    /** The reader closes the browser's question: refused, and it may be asked again. */
    dismiss: (which = asked.length - 1) => act(async () => asked[which]!.failure({ code: 1 })),
  }
}
