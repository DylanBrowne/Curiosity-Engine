// The stand-in itself: one test must not reach into the next.
import { expect, test } from 'vitest'
import { standIn } from './test-standin.ts'

let left: Promise<string>

test('a test leaves a request open', () => {
  const calls = standIn()

  left = fetch('/api/v1/left', { signal: new AbortController().signal }).then(
    () => 'answered',
    () => 'hung up',
  )

  expect(calls).toHaveLength(1)
})

// The app gives a request up after 10 s. Left open, it would do so in the middle of a later test.
test('it is hung up when that test ends', async () => {
  expect(await Promise.race([left, Promise.resolve('still open')])).toBe('hung up')
})
