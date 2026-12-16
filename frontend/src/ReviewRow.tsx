import type { FileResult, Review } from './api';

const stages = [
  ['queue', 'Queue'], ['config', 'Config'], ['diff', 'Diff'], ['indexCheck', 'Index check'],
  ['analysis', 'File analysis'], ['persistence', 'Save findings'], ['post', 'GitHub post']
];

const reasons: Record<string, string> = {
  INVALID_RESPONSE: 'Invalid model response',
  HTTP_ERROR: 'Provider error',
  TRANSPORT_ERROR: 'Network or timeout',
  CLIENT_ERROR: 'Client error',
  PROVIDER_COOLDOWN: 'Provider cooldown',
  INTERRUPTED: 'Interrupted'
};

const duration = (ms: number) => ms < 1000 ? ms + ' ms' : (ms / 1000).toFixed(2) + ' s';

function fileStatus(file: FileResult) {
  if (file.httpStatus != null) return 'HTTP ' + file.httpStatus;
  if (file.failure) return reasons[file.failure] ?? 'Model unavailable';
  if (file.engine === 'RULES') return 'AI disabled';
  return file.attempts > 1 ? 'Recovered on attempt ' + file.attempts : 'Valid response';
}

function Diagnostics({review}: {review: Review}) {
  const {trace, coverage: c} = review;
  if (!trace || !c) {
    return <p className="muted">{review.status === 'DONE'
      ? 'This review predates file tracking. Its original label does not establish AI coverage.'
      : 'File coverage is unavailable for this review.'}</p>;
  }
  const skipped = trace.eligibleFiles == null ? 0 : trace.eligibleFiles - c.reviewedFiles;
  return <section className="diagnostics">
    {c.reviewedFiles > 0 ? <>
      <div className="coverage">
        <strong>{c.percent}% AI coverage</strong>
        <span>{c.llmFiles} AI · {c.rulesFiles} rules</span>
        <span>{c.attempts} provider {c.attempts === 1 ? 'attempt' : 'attempts'} · {c.retries} retries</span>
      </div>
      <div className="coverage-track" aria-hidden="true"><div style={{width: (c.percent ?? 0) + '%'}}/></div>
      {!trace.llmConfigured && <p>AI was disabled. Static checks handled every reviewed file.</p>}
      {c.fallbackFiles > 0 && <p>Static checks covered {c.fallbackFiles} {c.fallbackFiles === 1 ? 'file' : 'files'} after the model failed to return a usable response.</p>}
      {skipped > 0 && <p>The review limit excluded {skipped} eligible {skipped === 1 ? 'file' : 'files'}.</p>}
    </> : <p>{review.status === 'FAILED' ? 'Analysis did not complete.' : 'No eligible files to review.'}</p>}
    <h3>Pipeline timing</h3>
    <dl className="timings">
      {stages.map(([key, title]) => trace.timingsMs[key] != null &&
        <div key={key}><dt>{title}</dt><dd>{duration(trace.timingsMs[key])}</dd></div>)}
    </dl>
    <small>Processing time excludes the queue. File reviews can overlap.</small>
    {trace.files.length > 0 && <details className="file-breakdown">
      <summary>File breakdown ({c.reviewedFiles})</summary>
      <div className="table-scroll">
        <table>
          <thead><tr><th>File</th><th>Engine</th><th>Outcome</th><th>Attempts</th><th>Provider</th><th>Total</th></tr></thead>
          <tbody>{trace.files.map((file,i) => <tr key={i}>
            <td><code>{file.path}</code></td><td>{file.engine}</td><td>{fileStatus(file)}</td>
            <td>{file.attempts}</td><td>{file.attempts ? duration(file.providerMs) : '—'}</td>
            <td>{duration(file.elapsedMs)}</td>
          </tr>)}</tbody>
        </table>
      </div>
    </details>}
  </section>;
}

export function ReviewRow({review: r}: {review: Review}) {
  const total = r.trace?.timingsMs.total;
  const c = r.coverage;
  const historical = !c && r.status === 'DONE';
  const engines = new Map(r.trace?.files.map(file => [file.path, file.engine]));
  return <details className="review-row">
    <summary>
      <span className="review-heading"><b>{r.repo} #{r.prNumber}</b> {r.prTitle}</span>
      <span className="badges">
        <em className={'pill ' + r.status.toLowerCase()}>{r.status}</em>
        {(historical || !!c?.reviewedFiles) && <em className={'pill ' + r.scoringMode.toLowerCase()}>
          {historical ? 'Original label · ' : ''}{r.scoringMode}
        </em>}
        {c?.percent != null && <b className="ai-count">AI {c.llmFiles}/{c.reviewedFiles} · {c.percent}%</b>}
        {historical && <span>Coverage unknown</span>}
        {total != null && <span>{duration(total)} processing</span>}
        {r.riskScore != null && <span>Risk {r.riskScore}/100</span>}
        <span>{r.findings.length} findings</span>
      </span>
    </summary>
    <div className="review-body">
      {r.errorMessage && <div className="err">{r.errorMessage}</div>}
      <Diagnostics review={r}/>
      {r.findings.length > 0 && <h3>Findings</h3>}
      {r.findings.map(f => <div className="finding" key={f.id}>
        <b className={'sev ' + f.severity.toLowerCase()}>{f.severity}</b>{' '}
        <code>{f.filePath}{f.line ? ':' + f.line : ''}</code> · {f.category}{' '}
        {engines.has(f.filePath) && <em className="pill">{engines.get(f.filePath)}</em>}
        <p>{f.message}</p>{f.suggestedFix && <pre>{f.suggestedFix}</pre>}
        {f.patternReference && <p className="muted">{f.patternReference}</p>}
      </div>)}
    </div>
  </details>;
}
