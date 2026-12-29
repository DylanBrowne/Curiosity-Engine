// A map is large and comes after the first screen. If its script cannot be loaded, or not in time,
// the map is missing, and nothing else is.
import { lazy, useEffect, type ComponentType } from 'react'

// How long the script of a map may take.
const SCRIPT_MS = 30_000

type Missing = { onMissing: () => void }

function NoMap({ onMissing }: Missing) {
  useEffect(onMissing, [onMissing])
  return null
}

export function lazyMap<P extends Missing>(load: () => Promise<{ default: ComponentType<P> }>) {
  return lazy<ComponentType<P>>(() => {
    let timer: ReturnType<typeof setTimeout> | undefined
    const late = new Promise<never>((_, giveUp) => {
      timer = setTimeout(giveUp, SCRIPT_MS)
    })
    return Promise.race([load(), late])
      .catch((): { default: ComponentType<P> } => ({ default: NoMap }))
      .finally(() => clearTimeout(timer))
  })
}
