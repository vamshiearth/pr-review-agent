import type { CSSProperties } from 'react'

/** The reviewer's marks on ordinary pages: the same red pencil as in the opening. */
const SHAPES = {
  strike: { box: '0 0 400 40', path: 'M4 24C60 17 118 22 176 18S300 14 396 21' },
  underline: { box: '0 0 400 24', path: 'M5 14C70 9 130 15 196 11S320 8 395 13' },
  ring: { box: '0 0 200 100', path: 'M66 9C24 14 4 34 6 54C9 82 54 95 104 94C158 92 196 74 194 46C191 18 140 4 88 7C70 8 52 12 40 18' },
  tick: { box: '0 0 60 50', path: 'M4 27C10 32 15 38 20 45C28 28 40 13 56 4' },
}

export function Mark({ shape, drawn = true, delay = 0, width = 5, style }: { shape: keyof typeof SHAPES; drawn?: boolean; delay?: number; width?: number; style?: CSSProperties }) {
  const { box, path } = SHAPES[shape]
  return (
    <svg className={`mark ${shape}`} viewBox={box} preserveAspectRatio="none" aria-hidden="true" data-drawn={drawn || undefined} style={{ '--delay': `${delay}ms`, ...style } as CSSProperties}>
      <path d={path} pathLength="1" strokeWidth={width} vectorEffect="non-scaling-stroke" />
    </svg>
  )
}

export function Logo() {
  return (
    <span className="logo">
      <svg viewBox="0 0 26 30" width="22" height="26" aria-hidden="true"><path d="M1 1h24v28H1z" fill="var(--paper)" stroke="var(--ink)" strokeWidth="1.6" /><path d="M6 7.500h9M6 12.500h14M6 22.500h7" stroke="var(--ink)" strokeWidth="2" /><path d="M5 17.800c5-1.200 10-1 15.500.2" stroke="var(--red)" strokeWidth="2.600" strokeLinecap="round" fill="none" /></svg>
      PR Review Agent
    </span>
  )
}
