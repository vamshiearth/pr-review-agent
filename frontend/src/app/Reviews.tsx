import { Search } from 'lucide-react'
import { useEffect, useId, useState } from 'react'
import { Score } from '../review/Score'
import type { ReviewSummary, ServiceStatus } from '../review/types'
import { ago, count, duration, fullTime } from '../ui/hooks'
import { useApi, useData, useSession } from './api'
import type { ReviewFilter } from './api'
import { Doing, Found, Loading, PageHead, reading, Trouble, useLink } from './parts'
import { replace } from './route'

export function ReviewRows({ reviews, showRepo = true }: { reviews: ReviewSummary[]; showRepo?: boolean }) {
  const link = useLink()
  return (
    <ul className="reviews">
      {reviews.map(({ review, counts }) => (
        <li key={review.id}>
          <a className="review-row" href={link(`reviews/${review.id}`)}>
            <Score risk={review.status === 'DONE' ? review.risk : null} size={44} />
            <span className="review-title"><strong>{review.title}</strong><small>{showRepo && `${review.repo} `}#{review.number}{review.author && ` by ${review.author}`}</small></span>
            <span className="review-found">{review.status === 'DONE' ? <Found counts={counts} /> : <Doing review={review} />}</span>
            <span className="review-when"><time dateTime={review.createdAt} title={fullTime(review.createdAt)}>{ago(review.createdAt)}</time><small>{review.state === 'OPEN' ? 'Open' : review.state === 'MERGED' ? 'Merged' : 'Closed'}</small></span>
          </a>
        </li>
      ))}
    </ul>
  )
}

export function Reviews({ query, status }: { query: URLSearchParams; status?: ServiceStatus }) {
  const api = useApi()
  const session = useSession()
  const link = useLink()
  const searchId = useId()
  const filter: ReviewFilter = { repo: query.get('repo') ?? '', q: query.get('q') ?? '', severity: query.get('severity') ?? '', latest: query.get('every') === null }
  const key = JSON.stringify(filter)
  const [text, setText] = useState(filter.q)
  const [more, setMore] = useState<{ key: string; rows: ReviewSummary[]; end: boolean }>({ key, rows: [], end: false })

  const { data, error, loading, reload } = useData(`reviews ${key}`, (from) => from.reviews({ ...filter, limit: 50 }), (rows) => (rows?.some(({ review }) => reading(review)) ? (api.example ? 700 : 4000) : 60_000))
  const { data: repositories } = useData('repositories', (from) => from.repositories())

  const set = (name: string, value: string | null) => {
    const next = new URLSearchParams(query)
    if (value) next.set(name, value)
    else next.delete(name)
    replace(link(`reviews${next.size ? `?${next}` : ''}`))
  }
  // Searching waits until the typing stops.
  useEffect(() => {
    if ((text ?? '').trim() === (query.get('q') ?? '')) return
    const timer = setTimeout(() => set('q', (text ?? '').trim()), 250)
    return () => clearTimeout(timer)
  })

  const filtered = !!(filter.repo || filter.q || filter.severity)
  // Somebody who has nothing to see yet gets the examples.
  useEffect(() => { if (data?.length === 0 && !filtered && !session && !api.example) replace('#/example/reviews') }, [data, filtered, session, api])

  const older = more.key === key ? more : { rows: [], end: false }
  const rows = [...(data ?? []), ...older.rows]
  const loadMore = async () => {
    const next = await api.reviews({ ...filter, limit: 50, before: rows.at(-1)!.review.id }).catch(() => null)
    if (next) setMore({ key, rows: [...older.rows, ...next], end: next.length < 50 })
  }
  const urgent = rows.filter(({ review, counts }) => review.state === 'OPEN' && counts.blockers > 0).length
  const resting = status?.ai.on && status.ai.restingSeconds > 0

  return (
    <>
      <PageHead title="Reviews">
        <p>{!data ? ' ' : urgent > 0 ? `${count(urgent, 'open pull request has', 'open pull requests have')} a blocker.` : rows.length ? 'No open pull request has a blocker.' : ''}</p>
      </PageHead>
      {resting && <p className="note">{status.ai.name && status.ai.name !== 'AI' ? status.ai.name : 'The AI'}’s quota is used up. It tries again in {duration(status.ai.restingSeconds)}. Until then, fixed checks read every file.</p>}
      <div className="sheet">
        <div className="filters" role="search">
          <label className="search" htmlFor={searchId}><Search size={18} aria-hidden="true" /><span className="hidden">Search</span><input id={searchId} type="search" value={text} onChange={(event) => setText(event.target.value)} placeholder="Title, number or author" /></label>
          <select aria-label="Repository" value={filter.repo} onChange={(event) => set('repo', event.target.value)}>
            <option value="">All repositories</option>
            {repositories?.map(({ name }) => <option key={name} value={name}>{name}</option>)}
            {filter.repo && !repositories?.some(({ name }) => name === filter.repo) && <option value={filter.repo}>{filter.repo}</option>}
          </select>
          <select aria-label="What was found" value={filter.severity} onChange={(event) => set('severity', event.target.value)}>
            <option value="">Any result</option>
            <option value="BLOCKER">With a blocker</option>
            <option value="WARNING">With a warning or worse</option>
          </select>
          <label className="check"><input type="checkbox" checked={!filter.latest} onChange={(event) => set('every', event.target.checked ? '1' : null)} />Every push</label>
        </div>
        {error && !data && <Trouble error={error} retry={reload} />}
        {loading && <Loading />}
        {data && rows.length > 0 && <ReviewRows reviews={rows} />}
        {data && rows.length === 0 && (filtered
          ? <div className="empty"><h2>Nothing matches.</h2><p>No review fits this search.</p><p className="actions"><button type="button" className="button plain" onClick={() => { setText(''); replace(link('reviews')) }}>Show all reviews</button></p></div>
          : <div className="empty"><h2>No review yet.</h2><p>Open a pull request in a repository that has the app, or push to one that’s open. The review shows up here by itself.</p>
              <p className="actions">{status && <a className="button" href={status.installUrl}>Choose repositories</a>}<a className="button plain" href="#/example/reviews">Look at examples</a></p></div>)}
        {data && data.length === 50 && !older.end && <p className="more"><button type="button" className="button plain" onClick={loadMore}>Show older reviews</button></p>}
      </div>
    </>
  )
}
