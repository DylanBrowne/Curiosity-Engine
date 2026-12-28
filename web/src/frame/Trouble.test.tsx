import { render, screen } from '@testing-library/react'
import { createMemoryRouter, type RouteObject } from 'react-router'
import { RouterProvider } from 'react-router/dom'
import { expect, test, vi } from 'vitest'
import { routes } from '../routes.tsx'

function Broken(): never {
  throw new Error('secret at 47.6,-122.3')
}

test('an error of a screen shows our own page without details', () => {
  // React reports the error to the console, which would be noise here.
  vi.spyOn(console, 'error').mockImplementation(() => undefined)
  vi.spyOn(console, 'warn').mockImplementation(() => undefined)
  const [frame] = routes
  const [screens] = frame!.children!
  // The app's own frame and error pages, around a screen that fails.
  const broken: RouteObject[] = [
    {
      path: '/',
      Component: frame!.Component,
      errorElement: frame!.errorElement,
      children: [{ errorElement: screens!.errorElement, children: [{ index: true, Component: Broken }] }],
    },
  ]

  render(<RouterProvider router={createMemoryRouter(broken)} />)

  expect(screen.getByRole('heading', { level: 1 }).textContent).toBe('Something went wrong')
  expect(screen.getByRole('button', { name: 'Try again' })).not.toBe(null)
  expect(screen.getByRole('navigation')).not.toBe(null)
  expect(document.body.textContent).not.toContain('secret')
  vi.restoreAllMocks()
})
