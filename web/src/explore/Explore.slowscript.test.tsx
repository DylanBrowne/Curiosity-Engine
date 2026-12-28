import { act, render, screen } from '@testing-library/react'
import { createMemoryRouter } from 'react-router'
import { RouterProvider } from 'react-router/dom'
import { expect, test, vi } from 'vitest'
import { routes } from '../routes.tsx'
import { answer, cards, standIn } from '../test-standin.ts'

// The script of the map is on its way until the test lets it come.
const script = vi.hoisted(() => ({ come: () => undefined as void }))
vi.mock('../map/MapView.tsx', () => new Promise((done) => {
  script.come = () => done({ default: () => <p>the map</p> })
}))

test('the script of the map gets 30 seconds, then the map is missing', async () => {
  vi.useFakeTimers()
  standIn(() => answer(cards(1, 8)))
  render(<RouterProvider router={createMemoryRouter(routes)} />)
  const missing = () => screen.queryByText('The map is missing. The places are in the list.', { selector: 'p' })

  await act(() => vi.advanceTimersByTimeAsync(29_000))
  expect(missing()).toBe(null)
  expect(screen.getByText('Loading the map', { selector: 'p' })).not.toBe(null)

  await act(() => vi.advanceTimersByTimeAsync(1_000))
  expect(missing()).not.toBe(null)
  expect(screen.queryByText('Loading the map', { selector: 'p' })).toBe(null)

  // Late, and nothing breaks.
  script.come()
  await act(() => vi.advanceTimersByTimeAsync(1_000))
  expect(screen.queryByText('the map')).toBe(null)
  expect(missing()).not.toBe(null)
  vi.useRealTimers()
})
