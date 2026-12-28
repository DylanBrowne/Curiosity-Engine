// The shore: a real one, the Olympic side of Hood Canal, turned so that the land climbs from the page
// up to the map. Its sheets are height lines of one ground, so a higher one always lies inside the
// lower ones. Nothing is drawn by hand.
import ground from './assets/shore.json'

/** How far the lying shore of a phone reaches below the map, and the standing one. */
export const spill = (lying: boolean) => (lying ? 30 : 60)

type Spot = [number, number]

const sheets: Spot[][][] = ground.sheets.map((rings) =>
  rings.map((flat) => {
    const ring: Spot[] = []
    for (let i = 0; i + 1 < flat.length; i += 2) ring.push([flat[i] ?? 0, flat[i + 1] ?? 0])
    return ring
  }),
)
const top = sheets.at(-1)?.[0] ?? []

// Standing: the land climbs from left to right. Lying (phone): from the foot of the map upwards.
function laid(width: number, height: number, lying: boolean) {
  const k = lying ? Math.max(0.62, width / 700) : Math.max(1, (height + spill(lying)) / ground.height)
  const put = ([x, y]: Spot): Spot => (lying ? [y * k, height + 18 - x * k] : [x * k, y * k])
  return { k, put }
}

const spots = (ring: Spot[]) => ring.map((spot) => spot.map((value) => value.toFixed(1)).join(' ')).join('L')

/** One closed path for each sheet, from the lowest to the top one, in the pixels of the map. */
export function outline(width: number, height: number, lying: boolean): string[] {
  const { k, put } = laid(width, height, lying)
  // Beyond the strip every sheet runs on to the edge of the window.
  const [x1, y1, x2, y2] = lying
    ? [-9, -9, width + 9, height + 20 - ground.width * k]
    : [(ground.width - 2) * k, -9, width + 9, height + spill(lying) + 40]
  // Same direction as the outlines, or the overlap would become a hole.
  const clockwise =
    top.reduce((sum, spot, i) => {
      const [a, b] = put(spot)
      const [c, d] = put(top[(i + 1) % top.length] ?? spot)
      return sum + a * d - c * b
    }, 0) > 0
  const rest: Spot[] = clockwise
    ? [[x1, y1], [x2, y1], [x2, y2], [x1, y2]]
    : [[x1, y1], [x1, y2], [x2, y2], [x2, y1]]
  const far = `M${spots(rest)}Z`
  return sheets.map((rings) => rings.map((ring) => `M${spots(ring.map(put))}Z`).join('') + far)
}

/**
 * How far the top sheet's edge leaves the map covered: `low` from the left within the lowest 90 px,
 * where the buttons stand, `widest` from the left anywhere, `foot` from below on a phone.
 */
export function reach(width: number, height: number, lying: boolean) {
  const { k, put } = laid(width, height, lying)
  const rim = top.map(put)
  if (lying) {
    const inside = rim.filter(([x, y]) => x > 4 && x < width - 4 && y > height + 22 - ground.width * k)
    return { low: 0, widest: 0, foot: height - Math.min(height, ...inside.map(([, y]) => y)) }
  }
  const strip = rim.filter(([x, y]) => y > 0 && y < height && x < (ground.width - 4) * k)
  return {
    low: Math.max(0, ...strip.filter(([, y]) => y > height - 90).map(([x]) => x)),
    widest: Math.max(0, ...strip.map(([x]) => x)),
    foot: 0,
  }
}
