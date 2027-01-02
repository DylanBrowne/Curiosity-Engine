// How easy a text is to read, calculated as WCAG does it. Only the tests use this: the app has its
// colors in tokens.css and style.ts.

export type Theme = 'dark' | 'light' | 'darkHigh' | 'lightHigh'

type Color = [red: number, green: number, blue: number, alpha: number]

/** `#rgb`, `#rrggbb` or `rgb(r g b / a)`, the ways the two files write a color. */
function parse(color: string): Color {
  const hex = /^#([0-9a-f]{3}|[0-9a-f]{6})$/i.exec(color)?.[1]
  if (hex) {
    const full = hex.length === 3 ? [...hex].map((one) => one + one).join('') : hex
    const part = (at: number) => parseInt(full.slice(at, at + 2), 16)
    return [part(0), part(2), part(4), 1]
  }
  const rgb = /^rgb\(\s*([\d.]+)\s+([\d.]+)\s+([\d.]+)\s*(?:\/\s*([\d.]+)\s*)?\)$/.exec(color)
  if (!rgb) throw new Error(`Not a color this can read: ${color}`)
  return [Number(rgb[1]), Number(rgb[2]), Number(rgb[3]), Number(rgb[4] ?? 1)]
}

/** A color that lies on a solid one. */
function over(top: Color, under: Color): Color {
  const alpha = top[3]
  const mix = (a: number, b: number) => a * alpha + b * (1 - alpha)
  return [mix(top[0], under[0]), mix(top[1], under[1]), mix(top[2], under[2]), 1]
}

function luminance([red, green, blue]: Color): number {
  const linear = (value: number) => {
    const part = value / 255
    return part <= 0.04045 ? part / 12.92 : ((part + 0.055) / 1.055) ** 2.4
  }
  return 0.2126 * linear(red) + 0.7152 * linear(green) + 0.0722 * linear(blue)
}

/**
 * The darkest and the lightest point of each scan of paper, as its red, green and blue all have it (they
 * are grey). Read from every pixel of the picture; e2e/access.spec.ts reads them again and compares.
 * `calm` lies behind the page and on the buttons, `map` over the canvas of the map.
 */
export const PAPER = { calm: [124, 132], map: [83, 169] } as const

/** How strongly the paper shows where neither --rough nor --map-rough says it. The browser test compares this too. */
export const PAPER_STRENGTH = { buttons: 1 } as const

/**
 * A solid color with one point of a scan laid on it in hard light, as the style sheets do. `grey` is
 * that point of the scan, `opacity` how strongly the paper shows.
 */
export function onPaper(color: string, grey: number, opacity: number): string {
  const [red, green, blue] = parse(color)
  const paper = grey / 255
  const blend = (value: number) => {
    const under = value / 255
    const hard = paper <= 0.5 ? under * 2 * paper : 1 - (1 - under) * (2 - 2 * paper)
    return (value + (hard * 255 - value) * opacity).toFixed(2)
  }
  return `rgb(${blend(red)} ${blend(green)} ${blend(blue)})`
}

/**
 * The contrast of a color against what it stands on. `grounds` are the colors under it, the lowest
 * first, which must be solid. Each later one lies on those before.
 */
export function ratio(color: string, ...grounds: string[]): number {
  const [lowest, ...rest] = grounds.map(parse)
  if (!lowest) throw new Error('A color needs something under it')
  const ground = rest.reduce((under, top) => over(top, under), lowest)
  const [light, dark] = [luminance(over(parse(color), ground)), luminance(ground)].sort((a, b) => b - a)
  return (light! + 0.05) / (dark! + 0.05)
}

/** The tokens of each theme, as the cascade of tokens.css gives them. */
export function themes(css: string): Record<Theme, Record<string, string>> {
  const block = (selector: string) => {
    const start = css.indexOf(`\n${selector} {`)
    if (start < 0) throw new Error(`tokens.css has no block ${selector}`)
    const body = css.slice(start, css.indexOf('\n}', start))
    return Object.fromEntries([...body.matchAll(/(--[\w-]+):\s*([^;]+);/g)].map((found) => [found[1]!, found[2]!.trim()]))
  }
  const dark = block(':root')
  const light = { ...dark, ...block(":root[data-theme='light']") }
  const more = block(":root[data-contrast='more']")
  return {
    dark,
    light,
    darkHigh: { ...dark, ...more },
    lightHigh: { ...light, ...more, ...block(":root[data-contrast='more'][data-theme='light']") },
  }
}
