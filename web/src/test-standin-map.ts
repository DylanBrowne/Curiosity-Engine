// The map as the tests see it: MapLibre does not run in jsdom. It keeps what it was asked to do
// and puts the markers into its box, so that they can be read and clicked.
import { vi } from 'vitest'
import type { Section } from './geo.ts'
import { createMap, type MapHandle } from './map/create.ts'

export function mapStandIn(part: Section = { west: -122.4, south: 47.55, east: -122.3, north: 47.65 }) {
  const maps: ReturnType<typeof build>[] = []
  // The size of the map's box, which a test can change.
  const screenSize = { width: 936, height: 612 }
  // What of the map is in sight, which a test can change as a reader who moves the map does.
  let seen = part

  function build(box: HTMLElement, options: Parameters<typeof createMap>[1]) {
    let marks: Parameters<MapHandle['put']>[0] = []
    const handle = {
      put: vi.fn<MapHandle['put']>((next) => {
        for (const old of marks) if (!next.some((one) => one.element === old.element)) old.element.remove()
        for (const one of next) if (!one.element.isConnected) box.append(one.element)
        marks = next
      }),
      dots: vi.fn<MapHandle['dots']>(),
      fit: vi.fn<MapHandle['fit']>(),
      show: vi.fn<MapHandle['show']>(),
      view: vi.fn<MapHandle['view']>(() => ({ center: { lat: 47.6, lon: -122.35 }, zoom: 11, size: { ...screenSize } })),
      stay: vi.fn<MapHandle['stay']>(),
      unreported: vi.fn<MapHandle['unreported']>(() => false),
      section: vi.fn<MapHandle['section']>(() => seen),
      zoom: vi.fn<MapHandle['zoom']>(),
      pad: vi.fn<MapHandle['pad']>(),
      remove: vi.fn<MapHandle['remove']>(),
    }
    return { handle, options, marks: () => marks }
  }

  vi.mocked(createMap).mockImplementation((box, options) => {
    const map = build(box, options)
    maps.push(map)
    return Promise.resolve(map.handle)
  })

  return {
    maps,
    size: screenSize,
    see(next: Section) {
      seen = next
    },
    /** The one map that is on the screen. */
    live() {
      const found = maps.filter((map) => map.handle.remove.mock.calls.length === 0)
      if (found.length !== 1) throw new Error(`${found.length} maps are alive`)
      return found[0]!
    },
  }
}
