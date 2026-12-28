import { act, render, screen } from '@testing-library/react'
import { useState } from 'react'
import { createMemoryRouter } from 'react-router'
import { RouterProvider } from 'react-router/dom'
import { expect, test } from 'vitest'
import { ScreenChanged } from './screenChanged.ts'
import { useHeading } from './useHeading.ts'

test('a new title on the same screen takes no focus', () => {
  let rename: (next: string) => void = () => {}
  function Screen() {
    const [title, setTitle] = useState('One')
    rename = setTitle
    const heading = useHeading(title)
    return (
      <>
        <h1 ref={heading} tabIndex={-1}>
          {title}
        </h1>
        <button type="button">elsewhere</button>
      </>
    )
  }
  const router = createMemoryRouter([{ path: '/', Component: Screen }])
  render(
    <ScreenChanged value>
      <RouterProvider router={router} />
    </ScreenChanged>,
  )
  expect(document.activeElement).toBe(screen.getByRole('heading'))
  act(() => screen.getByRole('button').focus())

  act(() => rename('Two'))

  expect(document.title).toBe('Two, Curiosity Engine')
  expect(document.activeElement).toBe(screen.getByRole('button'))
})
