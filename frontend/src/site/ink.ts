import written from './ink.json'

/** A point of a pencil line on the page, in decimetres from its top left corner, and half its width there. */
export type Dot = [x: number, y: number, width: number]
export type Stroke = Dot[]

/** Words in the reviewer's handwriting. scripts/ink.py traced them from the typeface into strokes. */
export function words(name: keyof typeof written, x: number, y: number, size: number, tilt = 0): Stroke[] {
  const [c, s] = [Math.cos(tilt), Math.sin(tilt)]
  return (written[name] as unknown as Dot[][]).map((stroke) => stroke.map(([px, py, w]) =>
    [x + (px * c - py * s) * size, y + (px * s + py * c) * size, Math.min(w, 0.034) * size * 0.72]))
}

/** Nobody draws a straight line or a perfect circle by hand. */
const wobble = (i: number, seed: number) => (Math.sin(i * 0.9 + seed) + Math.sin(i * 0.37 + seed * 2.1)) * 0.5

export function line(x1: number, y1: number, x2: number, y2: number, width = 0.0075, seed = 1): Stroke {
  const steps = Math.max(8, Math.round(Math.hypot(x2 - x1, y2 - y1) / 0.03))
  return Array.from({ length: steps + 1 }, (_, i) => {
    const t = i / steps
    return [x1 + (x2 - x1) * t, y1 + (y2 - y1) * t + wobble(i, seed) * 0.0035 - Math.sin(t * Math.PI) * 0.004, width * (0.75 + 0.35 * Math.sin(t * 2.6 + 0.4))]
  })
}

/** Starts at the top left, goes around once and overshoots, like people circle a word. */
export function ring(x: number, y: number, rx: number, ry: number, width = 0.0085, seed = 1): Stroke {
  return Array.from({ length: 58 }, (_, i) => {
    const t = i / 57
    const angle = -2.3 + t * Math.PI * 2.16
    const grow = 0.95 + t * 0.1
    return [x + Math.cos(angle) * rx * grow + wobble(i, seed) * 0.004, y + Math.sin(angle) * ry * grow + wobble(i, seed + 3) * 0.004, width * (0.8 + 0.3 * Math.sin(t * 5))]
  })
}

/** A bent line from what is meant to what is said about it. */
export function bend(x1: number, y1: number, cx: number, cy: number, x2: number, y2: number, width = 0.007): Stroke {
  return Array.from({ length: 19 }, (_, i) => {
    const t = i / 18
    const u = 1 - t
    return [u * u * x1 + 2 * u * t * cx + t * t * x2, u * u * y1 + 2 * u * t * cy + t * t * y2 + wobble(i, 4) * 0.002, width * (1 - 0.3 * t)]
  })
}

export const tick = (x: number, y: number, size: number): Stroke[] => [[
  [x, y, 0.008], [x + size * 0.12, y + size * 0.18, 0.011], [x + size * 0.24, y + size * 0.36, 0.013], [x + size * 0.34, y + size * 0.46, 0.012],
  [x + size * 0.46, y + size * 0.24, 0.011], [x + size * 0.62, y - size * 0.04, 0.01], [x + size * 0.8, y - size * 0.3, 0.008], [x + size, y - size * 0.55, 0.005],
]]

const PEN_UP = 2.6

/** The strokes one after another, with the way of the pencil through the air in between. */
export class Writing {
  readonly strokes: { dots: Stroke; at: number[] }[] = []
  readonly length: number

  constructor(strokes: Stroke[]) {
    let time = 0
    let last: Dot | null = null
    for (const dots of strokes) {
      if (last) time += 0.05 + Math.hypot(dots[0][0] - last[0], dots[0][1] - last[1]) / PEN_UP
      const at = dots.map((dot, i) => (time += i ? Math.hypot(dot[0] - dots[i - 1][0], dot[1] - dots[i - 1][1]) : 0))
      this.strokes.push({ dots, at })
      last = dots[dots.length - 1]
    }
    this.length = time
  }

  /** Where the point of the pencil is at `time`, and how high above the paper. */
  tip(time: number): [x: number, y: number, up: number] {
    const { strokes } = this
    let i = strokes.length - 1
    while (i > 0 && strokes[i].at[0] > time) i--
    const { dots, at } = strokes[i]
    const end = at[at.length - 1]
    if (time <= end || i === strokes.length - 1) {
      let k = 1
      while (k < at.length - 1 && at[k] < time) k++
      const t = Math.min(1, Math.max(0, (time - at[k - 1]) / Math.max(1e-6, at[k] - at[k - 1])))
      return [dots[k - 1][0] + (dots[k][0] - dots[k - 1][0]) * t, dots[k - 1][1] + (dots[k][1] - dots[k - 1][1]) * t, 0]
    }
    const next = strokes[i + 1]
    const from = dots[dots.length - 1]
    const t = (time - end) / (next.at[0] - end)
    const s = t * t * (3 - 2 * t)
    const far = Math.hypot(next.dots[0][0] - from[0], next.dots[0][1] - from[1])
    return [from[0] + (next.dots[0][0] - from[0]) * s, from[1] + (next.dots[0][1] - from[1]) * s, Math.sin(t * Math.PI) * Math.min(0.16, 0.02 + far * 0.3)]
  }
}
