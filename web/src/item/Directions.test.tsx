import { StrictMode } from 'react'
import { act, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { createMemoryRouter } from 'react-router'
import { RouterProvider } from 'react-router/dom'
import { beforeEach, expect, test } from 'vitest'
import { routes } from '../routes.tsx'
import { settings } from '../settings/settings.ts'
import { page, standIn } from '../test-standin.ts'
import { directionsTo } from './directionsTo.ts'
import { pages } from './pages.ts'

const AT = { lat: 47.6131, lon: -122.3315 }
const GOOGLE = 'https://www.google.com/maps/dir/?api=1&destination=47.6131%2C-122.3315'
const APPLE = 'https://maps.apple.com/directions?destination=47.6131%2C-122.3315'
const WAZE = 'https://waze.com/ul?ll=47.6131%2C-122.3315&navigate=yes'

beforeEach(() => {
  pages.clear()
  settings.reset()
})

async function open() {
  standIn(() => page(1, { location: AT }))
  render(
    <StrictMode>
      <RouterProvider router={createMemoryRouter(routes, { initialEntries: ['/items/Q1'] })} />
    </StrictMode>,
  )
  await act(async () => {})
}

const button = () => screen.getByRole('button', { name: 'Directions' })
const dialog = () => screen.queryByRole('dialog', { name: 'Open directions in' })
const inDialog = () => within(dialog()!)

test('directionsAskOnce: the three addresses, letter by letter', () => {
  expect(directionsTo('google', AT)).toBe(GOOGLE)
  expect(directionsTo('apple', AT)).toBe(APPLE)
  expect(directionsTo('waze', AT)).toBe(WAZE)
})

test('directionsAskOnce: the first click asks which app', async () => {
  await open()
  expect(dialog()).toBe(null)

  await userEvent.click(button())

  const apps = inDialog().getAllByRole('link')
  expect(apps.map((one) => [one.textContent, one.getAttribute('href'), one.getAttribute('target'), one.getAttribute('rel')])).toEqual([
    ['Google Maps', GOOGLE, '_blank', 'noopener noreferrer'],
    ['Apple Maps', APPLE, '_blank', 'noopener noreferrer'],
    ['Waze', WAZE, '_blank', 'noopener noreferrer'],
  ])
  expect(inDialog().getByRole('checkbox', { name: 'Remember my choice' })).not.toBe(null)
  expect(inDialog().getByRole('button', { name: 'Cancel' })).not.toBe(null)
})

test('directionsAskOnce: a remembered choice is a plain link', async () => {
  await open()
  await userEvent.click(button())
  await userEvent.click(inDialog().getByRole('checkbox'))

  await userEvent.click(inDialog().getByRole('link', { name: 'Waze' }))

  expect(dialog()).toBe(null)
  expect(settings.get().directions).toBe('waze')
  const link = screen.getByRole('link', { name: 'Directions in Waze' })
  expect(link.getAttribute('href')).toBe(WAZE)
  expect(link.getAttribute('target')).toBe('_blank')
  expect(screen.queryByRole('button', { name: 'Directions' })).toBe(null)
  expect(document.activeElement).toBe(link)
})

test('a choice without the tick is not remembered', async () => {
  await open()
  await userEvent.click(button())

  await userEvent.click(inDialog().getByRole('link', { name: 'Apple Maps' }))

  expect(dialog()).toBe(null)
  expect(settings.get().directions).toBe('ask')
  expect(document.activeElement).toBe(button())
})

test.each(['Escape', 'Cancel'])('directionsAskOnce: %s gives the focus back to the button', async (way) => {
  await open()
  await userEvent.click(button())
  expect(document.activeElement).not.toBe(button())

  if (way === 'Escape') await userEvent.keyboard('{Escape}')
  else await userEvent.click(inDialog().getByRole('button', { name: 'Cancel' }))

  expect(dialog()).toBe(null)
  expect(document.activeElement).toBe(button())
  // A tick that was not used is gone too.
  await userEvent.click(button())
  expect((inDialog().getByRole('checkbox') as HTMLInputElement).checked).toBe(false)
})
