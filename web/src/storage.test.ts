import { afterEach, describe, expect, test, vi } from 'vitest'
import { read, write } from './storage.ts'

const isText = (value: unknown): value is string => typeof value === 'string'

afterEach(() => {
  vi.restoreAllMocks()
  localStorage.clear()
  sessionStorage.clear()
})

const forbidden = () => {
  throw new DOMException('no', 'SecurityError')
}

test('what was written is read, each store for itself', () => {
  write('local', 'key', 'kept')
  write('session', 'key', 'for the tab')

  expect(read('local', 'key', isText)).toBe('kept')
  expect(read('session', 'key', isText)).toBe('for the tab')
})

test.each([
  ['nothing', null],
  ['no JSON', '{'],
  ['another shape', '{"a":1}'],
])('%s is read as null', (_case, stored) => {
  if (stored !== null) localStorage.setItem('key', stored)

  expect(read('local', 'key', isText)).toBeNull()
})

describe('storage that does not work never throws', () => {
  test('forbidden to read and to write', () => {
    vi.spyOn(window, 'localStorage', 'get').mockImplementation(forbidden)

    expect(() => write('local', 'key', 'x')).not.toThrow()
    expect(read('local', 'key', isText)).toBeNull()
  })

  test('full', () => {
    vi.spyOn(Storage.prototype, 'setItem').mockImplementation(() => {
      throw new DOMException('full', 'QuotaExceededError')
    })

    expect(() => write('session', 'key', 'x')).not.toThrow()
  })
})
