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
  const first = region.lastElementChild
  expect(first?.textContent).toBe('8 new places')

  // A screen reader only speaks about what changes, so the same words need a new element.
  act(() => announce('8 new places'))
  expect(region.lastElementChild?.textContent).toBe('8 new places')
  expect(region.lastElementChild).not.toBe(first)
})

test('two that come together are both there, and only what is new is read', () => {
  standIn()
  render(<RouterProvider router={createMemoryRouter(routes)} />)
  const region = screen.getByRole('status')

  act(() => {
    announce('The map is missing.')
    announce('This could not be loaded')
  })

  expect([...region.children].slice(-2).map((one) => one.textContent)).toEqual(['The map is missing.', 'This could not be loaded'])
  expect(region.getAttribute('aria-atomic')).toBe('false')
})
