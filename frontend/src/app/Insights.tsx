import { useState } from 'react'
import { CHECK_NAMES, SEVERITY_NAMES } from '../review/rules'
import { CATEGORIES, SEVERITIES } from '../review/types'
import type { Insights as Data } from '../review/types'
import { ago, count, duration } from '../ui/hooks'
import { useData } from './api'
import { Loading, PageHead, Trouble, useLink } from './parts'
import { replace } from './route'

const DAY = 86_400_000
const DATE = new Intl.DateTimeFormat('en', { day: 'numeric', month: 'short' })
const median = (values: number[]) => { const sorted = [...values].sort((a, b) => a - b); return sorted[Math.floor((sorted.length - 1) / 2)] ?? 0 }

export function Insights({ query }: { query: URLSearchParams }) {
  const link = useLink()
  const days = [7, 30, 90].includes(Number(query.get('days'))) ? Number(query.get('days')) : 30
  const { data, error, loading, reload } = useData(`insights ${days}`, (from) => from.insights(days))
  return (
    <>
      <PageHead title="Insights">
        <label className="head-field">Period <select value={days} onChange={(event) => replace(link(`insights?days=${event.target.value}`))}>
          <option value="7">Last 7 days</option><option value="30">Last 30 days</option><option value="90">Last 90 days</option>
        </select></label>
      </PageHead>
      {error && !data && <div className="sheet"><Trouble error={error} retry={reload} /></div>}
      {loading && <div className="sheet"><Loading /></div>}
      {data?.reviews.length === 0 && <div className="sheet empty"><h2>Nothing to show yet.</h2><p>There was no review in the last {days} days.</p></div>}
      {data && data.reviews.length > 0 && <Charts data={data} />}
    </>
  )
}

function Charts({ data }: { data: Data }) {
  const { reviews, categories, days } = data
  const files = reviews.reduce((sum, review) => sum + (review.files ?? 0), 0)
  const ai = reviews.reduce((sum, review) => sum + (review.aiFiles ?? 0), 0)
  const times = reviews.map((review) => review.seconds).filter((seconds) => seconds > 0)
  const clean = reviews.filter((review) => review.risk === 0).length
  return (
    <div className="insights">
      <dl className="sheet figures">
        <div><dt>Reviews</dt><dd>{reviews.length}</dd><dd>{clean ? `${clean} had nothing to report` : 'Each one had something to report'}</dd></div>
        <div><dt>Time for a typical review</dt><dd>{times.length ? duration(median(times)) : '–'}</dd><dd>{times.length ? `The slowest took ${duration(Math.max(...times))}` : 'Not measured'}</dd></div>
        <div><dt>Files read by the AI</dt><dd>{files ? `${Math.round((ai / files) * 100)}%` : '–'}</dd><dd>{ai} of {count(files, 'file')}. Fixed checks read the rest</dd></div>
      </dl>
      <Risks reviews={reviews} days={days} />
      <Categories categories={categories} />
    </div>
  )
}

/** Every review is a dot, and every dot opens its review. */
function Risks({ reviews, days }: { reviews: Data['reviews']; days: number }) {
  const link = useLink()
  const [now] = useState(() => Date.now())
  const [at, setAt] = useState<number | null>(null)
  const start = now - days * DAY
  const left = (iso: string) => Math.min(100, Math.max(0, ((new Date(iso).getTime() - start) / (now - start)) * 100))
  const shown = reviews.find((review) => review.id === at)
  return (
    <section className="sheet chart">
      <h2>Risk of every review</h2>
      <div className="dots" onPointerLeave={() => setAt(null)}>
        {[100, 75, 50, 25, 0].map((value) => <span className="line" key={value} style={{ bottom: `${value}%` }}><small>{value}</small></span>)}
        {reviews.filter((review) => review.risk !== null).map((review) => (
          <a key={review.id} href={link(`reviews/${review.id}`)} style={{ left: `${left(review.at)}%`, bottom: `${review.risk}%` }} aria-label={`${review.repo} #${review.number}: risk ${review.risk}, ${ago(review.at)}`}
            onPointerEnter={() => setAt(review.id)} onFocus={() => setAt(review.id)} onBlur={() => setAt(null)} />
        ))}
        {shown && <p className="tip" style={{ left: `${left(shown.at)}%`, bottom: `${shown.risk}%` }} data-side={left(shown.at) > 60 ? 'left' : 'right'}><strong>Risk {shown.risk}</strong><span>{shown.repo} #{shown.number}</span><span>{ago(shown.at)}</span></p>}
      </div>
      <p className="dates">{[0, 0.5, 1].map((part) => <span key={part}>{part === 1 ? 'Today' : DATE.format(start + (now - start) * part)}</span>)}</p>
    </section>
  )
}

function Categories({ categories }: { categories: Data['categories'] }) {
  const rows = CATEGORIES.map((category) => {
    const parts = SEVERITIES.map((severity) => ({ severity, n: categories.find((one) => one.category === category && one.severity === severity)?.count ?? 0 }))
    return { category, parts, total: parts.reduce((sum, { n }) => sum + n, 0) }
  }).filter(({ total }) => total > 0).sort((a, b) => b.total - a.total)
  const most = Math.max(1, ...rows.map(({ total }) => total))
  if (!rows.length) return null
  return (
    <section className="sheet chart">
      <div className="chart-head"><h2>What it finds</h2><p className="legend">{SEVERITIES.map((severity) => <span key={severity} className={severity}>{SEVERITY_NAMES[severity]}</span>)}</p></div>
      <ul className="bars">{rows.map(({ category, parts, total }) => (
        <li key={category}>
          <span>{CHECK_NAMES[category].name}</span>
          <span className="amount">{parts.filter(({ n }) => n > 0).map(({ severity, n }) => <i key={severity} className={severity} style={{ width: `${(n / most) * 100}%` }} title={count(n, SEVERITY_NAMES[severity].toLowerCase())} />)}</span>
          <strong>{total}</strong>
          <span className="hidden">{parts.filter(({ n }) => n > 0).map(({ severity, n }) => count(n, SEVERITY_NAMES[severity].toLowerCase())).join(', ')}</span>
        </li>
      ))}</ul>
    </section>
  )
}
