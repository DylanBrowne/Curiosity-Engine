// The small script in index.html colors the page before the app's script is there. It repeats a rule
// of the app, so these tests hold the two against each other.
import { afterEach, beforeEach, describe, expect, test, vi } from 'vitest'
import html from '../../index.html?raw'

beforeEach(() => {
  vi.resetModules()
})

afterEach(() => {
  vi.restoreAllMocks()
  localStorage.clear()
  delete document.documentElement.dataset.theme
})

const inline = () =>
  new DOMParser().parseFromString(html, 'text/html').head.querySelector('script:not([src], [type])')?.textContent

function device(prefers: 'light' | 'dark') {
  vi.stubGlobal('matchMedia', (query: string) => ({
    matches: query === `(prefers-color-scheme: ${prefers})`,
    addEventListener: () => undefined,
    removeEventListener: () => undefined,
  }))
}

/** The theme the page has before the app's script, and the one the app then gives it. */
async function themes() {
  const script = inline()
  if (!script) throw new Error('index.html has no inline script in its head')
  delete document.documentElement.dataset.theme
  new Function(script)()
  const before = document.documentElement.dataset.theme

  delete document.documentElement.dataset.theme
  const { applySettings } = await import('./apply.ts')
  applySettings()()
  return { before, app: document.documentElement.dataset.theme }
}

const both = (theme: string) => ({ before: theme, app: theme })

describe.each(['light', 'dark'] as const)('on a %s device', (prefers) => {
  beforeEach(() => device(prefers))

  test('nothing stored', async () => {
    expect(await themes()).toEqual(both(prefers))
  })

  test.each([
    ['system', prefers],
    ['light', 'light'],
    ['dark', 'dark'],
  ] as const)('the choice %s', async (appearance, theme) => {
    // Written by the real store, so that a new key or shape fails here.
    const { settings } = await import('./settings.ts')
    settings.set({ appearance })
    vi.resetModules()

    expect(await themes()).toEqual(both(theme))
  })

  test.each(['{', 'null', '"light"', '{}', '{"appearance":"purple"}', '{"appearance":null}'])(
    'broken storage: %s',
    async (stored) => {
      localStorage.setItem('curiosity.settings.1', stored)

      expect(await themes()).toEqual(both(prefers))
    },
  )

  test('storage that throws', async () => {
    vi.spyOn(window, 'localStorage', 'get').mockImplementation(() => {
      throw new DOMException('no', 'SecurityError')
    })

    expect(await themes()).toEqual(both(prefers))
  })
})
