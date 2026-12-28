import { useLayoutEffect, useRef, useState, type ReactNode } from 'react'
import paperScan from './assets/paper.webp'
import { outline, reach, spill } from './outline.ts'
import './Shore.css'

export type Reach = ReturnType<typeof reach>

// The colors of the sheets, from the tokens, and how far each reaches below the map: cut by hand, not by ruler.
const SHEETS = [
  { color: '--s0', foot: 31 },
  { color: '--s1', foot: 25 },
  { color: '--s2', foot: 20 },
  { color: '--s3', foot: 14 },
  { color: '--s4', foot: 9 },
  { color: '--s6', foot: 5 },
]
// A sheet lies on the others: a close dark shadow where it touches, and a wide soft one.
const SHADOWS = [
  { color: '--shore-shadow', blur: 15, x: -3, y: 6 },
  { color: '--shore-shadow-close', blur: 2.5, x: -0.8, y: 1.2 },
]

function draw(shore: HTMLCanvasElement, width: number, height: number, lying: boolean, paths: string[], paper: HTMLImageElement) {
  const ratio = window.devicePixelRatio || 1
  const high = height + spill(lying)
  const piece = document.createElement('canvas')
  for (const canvas of [shore, piece]) {
    canvas.width = width * ratio
    canvas.height = high * ratio
  }
  shore.style.width = `${width}px`
  shore.style.height = `${high}px`
  const all = shore.getContext('2d')
  const one = piece.getContext('2d')
  if (!all || !one) return
  const css = getComputedStyle(document.documentElement)

  SHEETS.forEach(({ color, foot }, n) => {
    // One sheet by itself: its shape, its color, its own stretch of the paper.
    one.globalCompositeOperation = 'source-over'
    one.setTransform(1, 0, 0, 1, 0, 0)
    one.clearRect(0, 0, piece.width, piece.height)
    one.scale(ratio, ratio)
    const shape = new Path2D(paths[n])
    one.save()
    one.beginPath()
    one.rect(0, 0, width, lying ? high : height + foot)
    one.clip()
    one.fillStyle = css.getPropertyValue(color).trim()
    one.fill(shape)
    const grain = paper.complete && paper.naturalWidth ? one.createPattern(paper, 'repeat') : null
    if (grain) {
      grain.setTransform(new DOMMatrix().translate(n * 137, n * 211).scale(0.42))
      one.globalCompositeOperation = 'hard-light'
      one.globalAlpha = 0.9
      one.fillStyle = grain
      one.clip(shape)
      one.fillRect(0, 0, width, high)
      one.globalAlpha = 1
    }
    one.restore()
    for (const shadow of SHADOWS) {
      all.shadowColor = css.getPropertyValue(shadow.color).trim()
      all.shadowBlur = shadow.blur * ratio
      all.shadowOffsetX = shadow.x * ratio
      all.shadowOffsetY = shadow.y * ratio
      all.drawImage(piece, 0, 0)
    }
    all.shadowColor = 'transparent'
  })
}

/**
 * The sheets of paper under the edge of the map, and the paper of the map itself, which is cut along
 * the top sheet. It fills its parent, and tells it in --shore and --shore-low what the buttons must
 * keep clear of.
 */
export function Shore({ lying, onReach, children }: { lying: boolean; onReach: (reach: Reach, width: number) => void; children: ReactNode }) {
  const canvas = useRef<HTMLCanvasElement>(null)
  const [cut, setCut] = useState<string>()
  const told = useRef(onReach)

  useLayoutEffect(() => {
    told.current = onReach
  })

  useLayoutEffect(() => {
    const shore = canvas.current
    const parent = shore?.parentElement
    if (!shore || !parent) return
    const paper = new Image()
    const redraw = () => {
      const { clientWidth: width, clientHeight: height } = parent
      if (!width || !height) return
      const paths = outline(width, height, lying)
      const covered = reach(width, height, lying)
      setCut(`path("${paths.at(-1)}")`)
      parent.style.setProperty('--shore', `${covered.low}px`)
      parent.style.setProperty('--shore-low', `${covered.foot}px`)
      told.current(covered, width)
      draw(shore, width, height, lying, paths, paper)
    }
    paper.onload = redraw
    paper.src = paperScan
    redraw()
    const size = new ResizeObserver(redraw)
    size.observe(parent)
    // The sheets have other colors by day than by night.
    const theme = new MutationObserver(redraw)
    theme.observe(document.documentElement, { attributeFilter: ['data-theme'] })
    return () => {
      paper.onload = null
      size.disconnect()
      theme.disconnect()
    }
  }, [lying])

  return (
    <>
      <canvas ref={canvas} className="shore" aria-hidden="true" />
      <div className="map-paper" style={{ clipPath: cut }}>
        {children}
      </div>
    </>
  )
}
