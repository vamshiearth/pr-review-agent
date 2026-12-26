import { ArrowUpRight, RotateCw } from 'lucide-react'
import { useCallback, useEffect, useMemo, useState } from 'react'
import { Remark } from '../review/Remark'
import { CHECK_NAMES, SEVERITY_NAMES } from '../review/rules'
import { Score } from '../review/Score'
import type { FileResult, Finding, ReviewDetail } from '../review/types'
import { ago, count, duration, fullTime, useMedia } from '../ui/hooks'
import { Mark } from '../ui/Pen'
import { signIn, useApi, useData, useSession } from './api'
import { CodeFile } from './CodeFile'
import { Doing, Loading, reading, Trouble, useLink } from './parts'

const called = (reader?: string | null) => (reader && reader !== 'AI' ? reader : 'The AI')
const why = (file: FileResult) => {
  const ai = called(file.reader)
  return file.httpStatus === 429 || file.failure === 'PROVIDER_COOLDOWN' ? `${ai}’s quota was used up`
    : file.failure === 'INVALID_RESPONSE' ? `${ai}’s answer couldn’t be read`
      : file.failure === 'TRANSPORT_ERROR' ? `${ai} couldn’t be reached`
        : file.failure === 'TIME_LIMIT' ? `${ai} took too long`
          : file.failure ? `${ai} had an error` : ''
}

/** The first thing to know, in a sentence. */
function verdict({ review, counts, coverage }: ReviewDetail) {
  if (review.status !== 'DONE') return ''
  const files = coverage?.reviewedFiles ?? review.files ?? 0
  if (files === 0) return 'There was nothing to read. Every changed file is generated, a picture, or ignored by your rules.'
  const parts = [counts.blockers && count(counts.blockers, 'blocker'), counts.warnings && count(counts.warnings, 'warning'), counts.nits && count(counts.nits, 'nit')].filter(Boolean)
  return parts.length ? `${parts.join(', ').replace(/, ([^,]*)$/, ' and $1')} in ${count(files, 'file')}.` : `Nothing to report in ${count(files, 'file')}.`
}
function whoRead({ coverage, trace }: ReviewDetail) {
  if (!coverage || !trace || coverage.reviewedFiles === 0) return ''
  const { reviewedFiles: all, llmFiles: ai, rulesFiles: rules } = coverage
  if (!trace.llmConfigured) return 'The AI is switched off, so fixed checks read every file.'
  const every = all === 1 ? 'the file' : all === 2 ? 'both files' : `all ${all} files`
  const readers = new Set(trace.files.map((file) => file.reader).filter(Boolean))
  const who = called(readers.size === 1 ? [...readers][0] : null)
  if (rules === 0) return `${who} read ${every}.`
  const reason = trace.files.map(why).find(Boolean)
  return `${ai === 0 ? `Fixed checks read ${every}.` : `${who} read ${ai} of ${all} files, and fixed checks read the other ${rules}.`}${reason ? ` ${reason}.` : ''}`
}

export function ReviewPage({ id }: { id: number }) {
  const api = useApi()
  const session = useSession()
  const link = useLink()
  const wide = useMedia('(min-width: 1081px)')
  const [active, setActive] = useState<number | null>(null)
  const [asking, setAsking] = useState('')
  const { data, error, reload } = useData(`review ${id}`, (from) => from.review(id), (now) => (now && reading(now.review) ? (api.example ? 700 : 3000) : 0))
  const done = data?.review.status === 'DONE'
  const { data: code, error: codeError } = useData(`code ${id} ${done}`, (from) => (done ? from.code(id) : Promise.resolve(null)))

  const byFile = useMemo(() => {
    const files = new Map<string, Finding[]>()
    for (const finding of data?.findings ?? []) files.set(finding.filePath, [...(files.get(finding.filePath) ?? []), finding])
    return files
  }, [data])
  // In the order in which they stand on the page, for the j and k keys.
  const inOrder = useMemo(() => (code ? [...code.filter((file) => byFile.has(file.path)).map((file) => file.path), ...[...byFile.keys()].filter((path) => !code.some((file) => file.path === path))] : [...byFile.keys()])
    .flatMap((path) => [...byFile.get(path)!].sort((a, b) => (a.line ?? 0) - (b.line ?? 0))), [code, byFile])

  const goTo = useCallback((finding: number) => {
    setActive(finding)
    const remark = document.getElementById(`finding-${finding}`)
    remark?.scrollIntoView({ block: 'center', behavior: window.matchMedia('(prefers-reduced-motion: reduce)').matches ? 'auto' : 'smooth' })
    remark?.focus({ preventScroll: true })
  }, [])
  useEffect(() => {
    const press = (event: KeyboardEvent) => {
      if (event.ctrlKey || event.metaKey || event.altKey || /^(INPUT|SELECT|TEXTAREA)$/.test((event.target as HTMLElement).tagName)) return
      const step = event.key === 'j' ? 1 : event.key === 'k' ? -1 : 0
      if (!step || !inOrder.length) return
      const now = inOrder.findIndex((finding) => finding.id === active)
      goTo(inOrder[Math.min(inOrder.length - 1, Math.max(0, now + step))].id)
    }
    window.addEventListener('keydown', press)
    return () => window.removeEventListener('keydown', press)
  }, [inOrder, active, goTo])

  if (error && !data) return <div className="sheet"><Trouble error={error} retry={reload} /></div>
  if (!data) return <div className="sheet"><Loading rows={7} /></div>

  const { review, coverage, trace, history } = data
  const again = async () => {
    setAsking('')
    try {
      const { id: next } = await api.rerun(id)
      window.location.hash = link(`reviews/${next}`)
    } catch (problem) { setAsking(problem instanceof Error ? problem.message : 'That didn’t work.') }
  }
  const clean = code?.filter((file) => !byFile.has(file.path)) ?? []
  const withoutCode = [...byFile].filter(([path]) => code && !code.some((file) => file.path === path))
  const newest = history[0]

  return (
    <article className="review">
      <header className="review-head">
        <div>
          <p className="crumbs"><a className="link" href={link(`reviews?repo=${encodeURIComponent(review.repo)}`)}>{review.repo}</a> #{review.number}{review.isPrivate && ' · Private'}</p>
          <h1>{review.title}</h1>
          <p className="review-meta">{review.author && `By ${review.author}. `}Reviewed <time dateTime={review.createdAt} title={fullTime(review.createdAt)}>{ago(review.createdAt)}</time>{review.headSha && <> at <code>{review.headSha.slice(0, 7)}</code></>}{done && trace?.timingsMs.total ? `, in ${duration(trace.timingsMs.total / 1000)}` : ''}.</p>
        </div>
        {done ? <Score risk={review.risk} size={104} label /> : <Doing review={review} />}
      </header>
      {newest && newest.id !== id && <p className="note">There is a newer review of this pull request. <a className="link" href={link(`reviews/${newest.id}`)}>Open it</a></p>}
      {data.configProblems.length > 0 && <div className="note"><p>Part of <code>.pr-agent.yaml</code> isn’t used:</p><ul>{data.configProblems.map((problem) => <li key={problem}>{problem}</li>)}</ul></div>}

      <div className="review-sum">
        <div>
          <p className="verdict">{done ? verdict(data) : review.status === 'FAILED' ? review.error ?? 'Something went wrong while reading it.' : review.status === 'REPLACED' ? 'New commits came in before this one was read.' : 'It’s reading the changes now. This page updates by itself.'}</p>
          <p>{whoRead(data)}{coverage && trace?.eligibleFiles && trace.eligibleFiles > coverage.reviewedFiles ? ` ${count(trace.eligibleFiles - coverage.reviewedFiles, 'more file')} not read, because a review stops at ${coverage.reviewedFiles}.` : ''}</p>
        </div>
        <p className="actions">
          {review.url && <a className="button" href={review.url}>Open on GitHub<ArrowUpRight size={17} /></a>}
          {(data.canRerun || (api.example && review.state === 'OPEN' && !reading(review))) && <button type="button" className="button plain" onClick={again}><RotateCw size={16} />Review again</button>}
          {!session && !api.example && review.state === 'OPEN' && <button type="button" className="button plain" onClick={signIn}>Sign in to review again</button>}
        </p>
      </div>
      {asking && <p className="note" role="alert">{asking}</p>}

      {inOrder.length > 1 && (
        <nav className="found-list" aria-label="Everything it found">
          <ol>{data.findings.map((finding) => (
            <li key={finding.id}><button type="button" aria-current={finding.id === active || undefined} onClick={() => goTo(finding.id)}>
              <span className={`severity ${finding.severity}`}>{SEVERITY_NAMES[finding.severity]}</span>
              <span>{CHECK_NAMES[finding.category].name}</span>
              <code>{finding.filePath.slice(finding.filePath.lastIndexOf('/') + 1)}{finding.line !== null && `:${finding.line}`}</code>
            </button></li>
          ))}</ol>
          <p className="keys">Press <kbd>j</kbd> and <kbd>k</kbd> to go from one to the next.</p>
        </nav>
      )}

      {done && !code && !codeError && <div className="sheet"><Loading rows={6} /></div>}
      {code?.filter((file) => byFile.has(file.path)).map((file) => <CodeFile key={file.path} file={file} findings={byFile.get(file.path)!} reader={trace?.files.find((one) => one.path === file.path)?.reader} wide={wide} active={active} onPick={setActive} />)}
      {(codeError || withoutCode.length > 0) && (
        <section className="file">
          {codeError && <p className="note">GitHub didn’t give us the code, so here are the remarks on their own.</p>}
          {(codeError ? [...byFile] : withoutCode).map(([path, findings]) => (
            <div key={path}><h2 className="file-name">{path}</h2><div className="remarks">{findings.map((finding) => (
              <article className="remark" key={finding.id} id={`finding-${finding.id}`} tabIndex={-1} data-on={finding.id === active || undefined}><Remark finding={finding} reader={trace?.files.find((one) => one.path === path)?.reader}>{finding.line !== null && <p className="remark-foot">Line {finding.line}</p>}</Remark></article>
            ))}</div></div>
          ))}
        </section>
      )}

      {trace && trace.fixed.length > 0 && (
        <section className="fixed">
          <h2>Fixed since the last review</h2>
          <ul>{trace.fixed.map((finding, i) => (
            <li key={i}><Mark shape="tick" width={3} /><div><p><s>{finding.message}</s></p><p className="quiet"><code>{finding.filePath}{finding.line !== null && `:${finding.line}`}</code></p></div></li>
          ))}</ul>
        </section>
      )}

      {done && trace && trace.files.length > 0 && (
        <section className="read">
          <h2>How it was read</h2>
          <div className="read-body">
            <table>
              <thead><tr><th scope="col">File</th><th scope="col">Read by</th><th scope="col">Found</th></tr></thead>
              <tbody>{[...trace.files].sort((a, b) => Number(byFile.has(b.path)) - Number(byFile.has(a.path))).map((file) => (
                <tr key={file.path}><td><code>{file.path}</code></td><td>{file.engine === 'LLM' ? file.reader ?? 'AI' : 'Fixed checks'}{why(file) && trace.llmConfigured && <small>{why(file)}</small>}</td><td>{byFile.get(file.path)?.length ?? 'Nothing'}</td></tr>
              ))}</tbody>
            </table>
            <dl>
              {([['queue', 'Waited for its turn'], ['diff', 'Fetched the changes'], ['analysis', 'Read them'], ['post', 'Wrote the comments']] as const).map(([key, name]) => trace.timingsMs[key] === undefined ? null : <div key={key}><dt>{name}</dt><dd>{duration(trace.timingsMs[key] / 1000)}</dd></div>)}
              {trace.requests !== null && trace.requests > 0 && <div><dt>AI requests</dt><dd>{trace.requests}</dd></div>}
            </dl>
          </div>
        </section>
      )}

      {done && clean.length > 0 && (
        <details className="clean">
          <summary>{count(clean.length, 'file')} without a remark</summary>
          {clean.map((file) => <CodeFile key={file.path} file={file} findings={[]} wide={false} active={null} onPick={() => {}} />)}
        </details>
      )}

      {history.length > 1 && (
        <section className="history">
          <h2>Every review of this pull request</h2>
          <ol>{history.map((old) => (
            <li key={old.id}><a href={link(`reviews/${old.id}`)} aria-current={old.id === id ? 'page' : undefined}>
              <Score risk={old.status === 'DONE' ? old.risk : null} size={36} /><span><code>{old.headSha?.slice(0, 7)}</code><small>{old.status === 'DONE' ? ago(old.createdAt) : <Doing review={old} />}</small></span>
            </a></li>
          ))}</ol>
        </section>
      )}
    </article>
  )
}
