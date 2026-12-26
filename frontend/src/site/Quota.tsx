import { useState } from 'react'
import type { CSSProperties } from 'react'
import { Mark } from '../ui/Pen'
import { useSeen } from '../ui/hooks'

const FILES = 18
const states = (ai: string) => [
  { name: `${ai} answers`, read: 18, text: `${ai} read all 18 files.` },
  { name: 'It runs out halfway', read: 10, text: `${ai} read 10 of 18 files. Fixed checks read the other 8 (its quota is used up for now).` },
  { name: 'It doesn’t answer', read: 0, text: `${ai} did not answer, so fixed checks read all 18 files (its quota is used up for now).` },
  { name: 'You switch it off', read: -1, text: 'The AI is switched off, so fixed checks read every file.' },
]

/** Who read which file. The sentences are the ones the server writes in ReviewReport.java. */
export function Quota({ reader }: { reader: string | null }) {
  const STATES = states(reader ?? 'The AI')
  const [ref, seen] = useSeen<HTMLDivElement>()
  const [state, setState] = useState(1)
  const { read, text } = STATES[state]
  return (
    <section className="quota">
      <div className="wrap" ref={ref}>
        <header className="part-head">
          <h2>When the AI has no time, it says so.</h2>
          <p>An AI that got no answer and an AI that found nothing look the same from outside. So every review tells you who read what, and no file goes unread.</p>
        </header>
        <div className="quota-body">
          <div className="quota-states" role="group" aria-label="What happens with the AI">
            {STATES.map(({ name }, i) => <button type="button" key={name} aria-pressed={i === state} onClick={() => setState(i)}>{name}</button>)}
          </div>
          <div className="quota-files" aria-hidden="true">
            {Array.from({ length: FILES }, (_, i) => (
              <span key={i} className="mini" data-ai={i < read || undefined} style={{ '--i': i } as CSSProperties}>
                <i /><i /><i /><i />
                {i < read && <Mark shape="underline" drawn={seen} width={3.4} delay={i * 45} style={{ top: `${28 + ((i * 7) % 4) * 14}%` }} />}
              </span>
            ))}
          </div>
          <div className="quota-text">
            <p aria-live="polite">{text}</p>
            <p>AI plans allow only so many requests. So it asks about up to ten files at once: these 18 files take two requests, not 18.</p>
          </div>
        </div>
      </div>
    </section>
  )
}
