import { act, render, screen } from '@testing-library/react'
import { createMemoryRouter } from 'react-router'
import { RouterProvider } from 'react-router/dom'
import { beforeAll, expect, test, vi } from 'vitest'
import { routes } from '../routes.tsx'
import { answer, cards, standIn } from '../test-standin.ts'

// The script of the map cannot be loaded.
vi.mock('../map/MapView.tsx', () => {
  throw new TypeError('Failed to fetch dynamically imported module')
})

// Tried once before, so that what it takes to fail does not count against the test's wait for the screen.
beforeAll(() => import('../map/MapView.tsx').catch(() => undefined))

test('the screen stays, with the places in the list', async () => {
  standIn(() => answer(cards(1, 8)))

  render(<RouterProvider router={createMemoryRouter(routes)} />)

  expect(await screen.findByText('The map is missing. The places are in the list.', { selector: 'p' })).not.toBe(null)
  await act(async () => {})
  expect(screen.getByRole('heading', { level: 1 }).textContent).toBe('Place 1')
  expect(screen.queryByText('Something went wrong')).toBe(null)
})
