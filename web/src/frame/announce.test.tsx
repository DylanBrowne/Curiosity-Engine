import { act, render, screen } from '@testing-library/react'
import { createMemoryRouter } from 'react-router'
import { RouterProvider } from 'react-router/dom'
import { expect, test } from 'vitest'
import { routes } from '../routes.tsx'
import { standIn } from '../test-standin.ts'
import { announce } from './announce.ts'

test('a text is read out, also when it is the same as the one before', () => {
  // Explore asks for places when it opens. Here the answer never comes.
  standIn()
  render(<RouterProvider router={createMemoryRouter(routes)} />)
  const region = screen.getByRole('status')

  act(() => announce('8 new places'))
  const first = region.firstElementChild
  expect(region.textContent).toBe('8 new places')

  // A screen reader only speaks about what changes, so the same words need a new element.
  act(() => announce('8 new places'))
  expect(region.textContent).toBe('8 new places')
  expect(region.firstElementChild).not.toBe(first)
})
