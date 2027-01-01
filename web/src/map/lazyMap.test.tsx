import { cleanup, render, screen } from '@testing-library/react'
import { act } from 'react'
import { expect, test, vi } from 'vitest'
import { lazyMap } from './lazyMap.ts'

type Props = { onMissing: () => void }
const Drawn = () => <p>the map</p>

/** A screen with the map on it, as Explore and a page have one. */
async function screenWith(Map: ReturnType<typeof lazyMap<Props>>, onMissing = vi.fn()) {
  const tree = () => <Map onMissing={onMissing} />
  const view = render(tree())
  await act(async () => {})
  return { onMissing, again: () => view.rerender(tree()) }
}

test('a script that could not be loaded is tried once more by the next screen with a map', async () => {
  const load = vi.fn<() => Promise<{ default: typeof Drawn }>>()
    .mockRejectedValueOnce(new TypeError('Failed to fetch dynamically imported module'))
    .mockResolvedValue({ default: Drawn })
  const Map = lazyMap<Props>(load)

  const first = await screenWith(Map)
  expect(first.onMissing).toHaveBeenCalled()
  // Not by the screen that is there.
  first.again()
  await act(async () => {})
  expect(load).toHaveBeenCalledTimes(1)
  cleanup()

  const second = await screenWith(Map)

  expect(load).toHaveBeenCalledTimes(2)
  expect(screen.getByText('the map')).not.toBe(null)
  expect(second.onMissing).not.toHaveBeenCalled()
})

test('a script that failed twice says so on each screen, with one try for each', async () => {
  const load = vi.fn<() => Promise<{ default: typeof Drawn }>>().mockRejectedValue(new TypeError('no'))
  const Map = lazyMap<Props>(load)
  await screenWith(Map)
  cleanup()

  const second = await screenWith(Map)

  expect(load).toHaveBeenCalledTimes(2)
  expect(second.onMissing).toHaveBeenCalled()
})

test('a script that came is not asked for again', async () => {
  const load = vi.fn(() => Promise.resolve({ default: Drawn }))
  const Map = lazyMap<Props>(load)
  await screenWith(Map)
  cleanup()

  await screenWith(Map)

  expect(load).toHaveBeenCalledTimes(1)
})
