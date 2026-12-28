import { StrictMode } from 'react'
import { act, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { createMemoryRouter } from 'react-router'
import { RouterProvider } from 'react-router/dom'
import { beforeEach, expect, test } from 'vitest'
import { routes } from './routes.tsx'
import { standIn } from './test-standin.ts'

// Explore asks for places when it opens. Here the answer never comes.
beforeEach(() => {
  standIn()
})

function open(address: string) {
  const router = createMemoryRouter(routes, { initialEntries: [address] })
  render(
    <StrictMode>
      <RouterProvider router={router} />
    </StrictMode>,
  )
  return router
}

const heading = () => screen.getByRole('heading', { level: 1 })

test('unknownAddress', () => {
  open('/nothing/at/all')

  expect(heading().textContent).toBe('There is nothing here')
  expect(screen.getByRole('link', { name: 'Go to Explore' }).getAttribute('href')).toBe('/')
})

test('focusFollowsTheScreen', async () => {
  const router = open('/nothing/at/all')
  expect(document.activeElement).toBe(document.body)

  await userEvent.click(screen.getByRole('link', { name: 'Go to Explore' }))
  expect(document.activeElement).toBe(heading())
  expect(heading().textContent).toBe('Explore')

  // Back on the screen the app was opened with: that is a change of screen too.
  await act(() => router.navigate(-1))
  expect(heading().textContent).toBe('There is nothing here')
  expect(document.activeElement).toBe(heading())
})

test('theFocusStaysOnTheSameScreen', async () => {
  open('/')
  const menuLink = screen.getByRole('link', { name: 'Explore' })

  await userEvent.click(menuLink)

  expect(document.activeElement).toBe(menuLink)
})

test('titleFollowsTheScreen', async () => {
  open('/nothing/at/all')
  expect(document.title).toBe('There is nothing here, Curiosity Engine')

  await userEvent.click(screen.getByRole('link', { name: 'Go to Explore' }))

  expect(document.title).toBe('Curiosity Engine')
})
