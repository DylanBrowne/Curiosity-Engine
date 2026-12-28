// Puts on <html> what the styles read. "Like the system" is looked up in the device here, so the
// styles only know the outcome.
import { settings } from './settings.ts'

/** Sets the attributes now and on every later change. Returns how to stop. */
export function applySettings(): () => void {
  const light = window.matchMedia('(prefers-color-scheme: light)')
  const contrast = window.matchMedia('(prefers-contrast: more)')
  const still = window.matchMedia('(prefers-reduced-motion: reduce)')

  const apply = () => {
    const chosen = settings.get()
    const page = document.documentElement.dataset
    page.theme = chosen.appearance === 'system' ? (light.matches ? 'light' : 'dark') : chosen.appearance
    page.contrast = (chosen.contrast === 'system' ? contrast.matches : chosen.contrast === 'on') ? 'more' : 'normal'
    page.motion = (chosen.motion === 'system' ? still.matches : chosen.motion === 'less') ? 'less' : 'full'
    page.text = chosen.text
  }

  const device = [light, contrast, still]
  device.forEach((query) => query.addEventListener('change', apply))
  const unsubscribe = settings.subscribe(apply)
  apply()

  return () => {
    device.forEach((query) => query.removeEventListener('change', apply))
    unsubscribe()
  }
}
