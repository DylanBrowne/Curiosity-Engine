import { act, render, screen } from '@testing-library/react'
import { createMemoryRouter } from 'react-router'
import { RouterProvider } from 'react-router/dom'
import { expect, test, vi } from 'vitest'
import { routes } from '../routes.tsx'
import { page, standIn } from '../test-standin.ts'

// The script of the small map never comes.
vi.mock('./SmallMap.tsx', () => new Promise(() => {}))

test('the script of the small map gets 30 seconds, then the map is missing', async () => {
  vi.useFakeTimers()
  standIn(() => page(1))
  render(<RouterProvider router={createMemoryRouter(routes, { initialEntries: ['/items/Q1'] })} />)
  const missing = () => screen.queryByText('The map is missing.', { selector: 'p' })
  // The page comes first. Only then is its map asked for.
  await act(() => vi.advanceTimersByTimeAsync(0))

  await act(() => vi.advanceTimersByTimeAsync(29_000))
  expect(missing()).toBe(null)

  await act(() => vi.advanceTimersByTimeAsync(1_000))
  expect(missing()).not.toBe(null)
  vi.useRealTimers()
})
