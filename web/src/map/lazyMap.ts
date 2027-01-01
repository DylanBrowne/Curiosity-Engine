// A map is large and comes after the first screen. If its script cannot be loaded, or not in time,
// the map is missing, and nothing else is. The next screen with a map tries again.
import { createElement, lazy, Suspense, useEffect, useState, type ComponentType } from 'react'

// How long the script of a map may take.
const SCRIPT_MS = 30_000

type Missing = { onMissing: () => void }

function NoMap({ onMissing }: Missing) {
  useEffect(onMissing, [onMissing])
  return null
}

export function lazyMap<P extends Missing>(load: () => Promise<{ default: ComponentType<P> }>) {
  let failed = false
  // React keeps what a lazy component came to, also a failure: another try needs another one.
  const attempt = () =>
    lazy<ComponentType<P>>(() => {
      let timer: ReturnType<typeof setTimeout> | undefined
      const late = new Promise<never>((_, giveUp) => {
        timer = setTimeout(giveUp, SCRIPT_MS)
      })
      return Promise.race([load(), late])
        .catch((): { default: ComponentType<P> } => {
          failed = true
          return { default: NoMap }
        })
        .finally(() => clearTimeout(timer))
    })
  let latest = attempt()

  return function Lazily(props: P) {
    // Chosen when the screen comes and kept while it is there, so that it does not try over and over.
    // The Suspense is below this: React forgets the state of what is still waiting, and would choose anew.
    const [Map] = useState(() => {
      if (failed) {
        failed = false
        latest = attempt()
      }
      return latest
    })
    return createElement(Suspense, { fallback: null }, createElement(Map, props))
  }
}
