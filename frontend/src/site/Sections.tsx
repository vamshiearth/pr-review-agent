import { useEffect, useState } from 'react'
import { ApiContext } from '../app/api'
import { example } from '../app/example'
import { ReviewRows } from '../app/Reviews'
import type { ReviewSummary } from '../review/types'
import { NO_RULES } from '../review/rules'
import { RulesBuilder } from '../review/RulesBuilder'
import { useSeen } from '../ui/hooks'
import { Mark } from '../ui/Pen'
import { DEMO_PULL_REQUEST, PORTFOLIO, REPOSITORY } from './links'
import { RULES_EXAMPLE } from './samples'

export function HouseRules() {
  const [rules, setRules] = useState({ ...NO_RULES, overrides: { MISSING_TEST: 'WARNING' as const }, ignored: ['legacy/**'] })
  return (
    <section className="house" id="rules">
      <div className="wrap">
        <header className="part-head">
          <h2>Your team decides what counts.</h2>
          <p>One small file in your repository says what matters to you. Set it up here, and see what a review would look like with it.</p>
        </header>
        <RulesBuilder rules={rules} onChange={setRules as (next: typeof NO_RULES) => void} example={RULES_EXAMPLE} short />
      </div>
    </section>
  )
}

/** The app itself, with its example reviews. */
export function Shelf() {
  const [rows, setRows] = useState<ReviewSummary[]>([])
  useEffect(() => { void example.reviews({}).then((all) => setRows(all.slice(0, 5))) }, [])
  return (
    <section className="shelf">
      <div className="wrap">
        <header className="part-head">
          <h2>And every review in one place.</h2>
          <p>Which pull request needs you first? What did it say last week? Open one of these examples and look around. No account needed.</p>
        </header>
        <div className="shelf-sheet app"><ApiContext value={example}><ReviewRows reviews={rows} /></ApiContext></div>
        <p className="actions"><a className="button" href="#/reviews">Open real reviews</a><a className="button plain" href="#/example/insights">See the insights</a></p>
      </div>
    </section>
  )
}

const STEPS = [
  { title: 'Choose your repositories', text: 'GitHub asks which ones it may see. One is enough to start.' },
  { title: 'Open a pull request', text: 'Or push to one that’s open already. There is nothing to run and nothing to call.' },
  { title: 'Read the margin', text: 'The comments are on the lines they are about. Where the fix is one line, GitHub lets you take it with a click.' },
]

export function Start({ install, reader }: { install: string; reader: string | null }) {
  const [ref, seen] = useSeen<HTMLOListElement>()
  return (
    <section className="start" id="start">
      <div className="wrap">
        <header className="part-head">
          <h2>Set up in a minute.</h2>
          <p>It’s a GitHub App, so it needs no build step, no key and no server of yours.</p>
        </header>
        <ol className="steps" ref={ref}>
          {STEPS.map(({ title, text }, i) => (
            <li key={title}>
              <span className="step-number" aria-hidden="true">{i + 1}<Mark shape="ring" drawn={seen} delay={i * 260} width={3} /></span>
              <h3>{title}</h3>
              <p>{text}</p>
            </li>
          ))}
        </ol>
        <dl className="facts">
          <div><dt>What it may do</dt><dd>Read code, and write comments on pull requests. GitHub gives it no right to change your code.</dd></div>
          <div><dt>Where your code goes</dt><dd>The changed lines are sent to {reader ?? 'an AI model'} to be read. The server keeps the remarks, not your files. If the AI is off, nothing is sent.</dd></div>
          <div><dt>Who can see a review</dt><dd>For a private repository, only people who are signed in and can open it on GitHub.</dd></div>
        </dl>
        <p className="actions"><a className="button" href={install}>Add it to GitHub</a><a className="button plain" href={DEMO_PULL_REQUEST}>See a real review on GitHub</a></p>
      </div>
    </section>
  )
}

export function End({ install }: { install: string }) {
  return (
    <footer className="end">
      <div className="wrap">
        <p className="end-line">It comments. You decide.</p>
        <p className="end-more">It never approves, never blocks and never merges. That stays with people.</p>
        <p className="actions"><a className="button" href={install}>Add it to GitHub</a><a className="button plain" href="#/reviews">Open the reviews</a></p>
        <div className="end-foot">
          <p>Built by <a className="link" href={PORTFOLIO}>Vamshi Kasarla</a></p>
          <p><a className="link" href={REPOSITORY}>Source code</a></p>
        </div>
      </div>
    </footer>
  )
}
