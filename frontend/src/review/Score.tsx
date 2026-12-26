import type { CSSProperties } from 'react'
import { Mark } from '../ui/Pen'

const words = (risk: number) => (risk === 0 ? 'Nothing to report' : risk < 25 ? 'Low risk' : risk < 60 ? 'Look closely' : 'High risk')

/** The risk, written by the reviewer. Nothing found is a tick, not a zero. */
export function Score({ risk, size = 54, label = false }: { risk: number | null; size?: number; label?: boolean }) {
  return (
    <span className="score" style={{ '--size': `${size}px` } as CSSProperties} data-quiet={risk === null || undefined}>
      <span className="score-number" aria-hidden="true" key={risk}>
        {risk === null ? '–' : risk === 0 ? <Mark shape="tick" width={Math.max(2.5, size / 17)} /> : <>{risk}{risk >= 25 && <Mark shape="ring" width={Math.max(1.8, size / 26)} />}</>}
      </span>
      <span className={label ? 'score-label' : 'hidden'}>{risk === null ? 'No score yet' : label ? words(risk) : `Risk ${risk} out of 100`}</span>
    </span>
  )
}
