import type { ReactNode } from 'react'
import { useApi } from './api'
import type { ApiError } from './api'
import { count } from '../ui/hooks'
import type { Counts, Review } from '../review/types'

/** The address of a page inside the app, which stays among the examples if we are there. */
export function useLink() {
  const { example } = useApi()
  return (path: string) => `#/${example ? 'example/' : ''}${path}`
}

export function Found({ counts, none = 'Nothing found' }: { counts: Counts; none?: string }) {
  const parts = ([['BLOCKER', counts.blockers, 'blocker'], ['WARNING', counts.warnings, 'warning'], ['NIT', counts.nits, 'nit']] as const).filter(([, n]) => n > 0)
  if (!parts.length) return <span className="found quiet">{none}</span>
  return <span className="found">{parts.map(([severity, n, name]) => <span key={severity} className={`severity ${severity}`}>{count(n, name)}</span>)}</span>
}

export const reading = (review: Review) => review.status === 'QUEUED' || review.status === 'RUNNING'

export function Doing({ review }: { review: Review }) {
  if (review.status === 'QUEUED') return <span className="doing">Waiting for its turn</span>
  if (review.status === 'RUNNING') return <span className="doing" data-live>Reading</span>
  if (review.status === 'FAILED') return <span className="severity BLOCKER">It couldn’t read this one</span>
  return <span className="doing">Replaced by a newer push</span>
}

export function Trouble({ error, retry }: { error: ApiError; retry: () => void }) {
  return (
    <div className="empty" role="alert">
      <h2>{error.status === 404 ? 'It isn’t here.' : 'That didn’t work.'}</h2>
      <p>{error.message}</p>
      <p className="actions"><button type="button" className="button" onClick={retry}>Try again</button></p>
    </div>
  )
}

export function Loading({ rows = 5 }: { rows?: number }) {
  return <div className="loading" role="status"><span className="hidden">Loading</span>{Array.from({ length: rows }, (_, i) => <i key={i} />)}</div>
}

export function PageHead({ title, children }: { title: string; children?: ReactNode }) {
  return <div className="page-head"><h1>{title}</h1>{children}</div>
}
