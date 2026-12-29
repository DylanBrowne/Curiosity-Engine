import type { Point } from '../geo.ts'
import type { Settings } from '../settings/settings.ts'

export type App = Exclude<Settings['directions'], 'ask'>

// A web page cannot see which apps are there, so these are plain addresses of the web, without a key.
export function directionsTo(app: App, { lat, lon }: Point): string {
  const to = `${lat}%2C${lon}`
  if (app === 'google') return `https://www.google.com/maps/dir/?api=1&destination=${to}`
  if (app === 'apple') return `https://maps.apple.com/directions?destination=${to}`
  return `https://waze.com/ul?ll=${to}&navigate=yes`
}
