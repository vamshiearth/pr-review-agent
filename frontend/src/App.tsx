
import { useEffect, useState } from 'react'; import { api, Review, Stats, Installation } from './api';
const SEV = ['ALL','BLOCKER','WARNING','NIT'];
export default function App(){
  const [reviews,setReviews]=useState<Review[]>([]); const [stats,setStats]=useState<Stats|null>(null);
  const [installs,setInstalls]=useState<Installation[]>([]); const [filter,setFilter]=useState('ALL');
  const [selected,setSelected]=useState<Review|null>(null); const [error,setError]=useState('');
  useEffect(()=>{ api.stats().then(setStats).catch(()=>setError('Backend not reachable — is the API running?'));
    api.installations().then(setInstalls).catch(()=>{}); },[]);
  useEffect(()=>{ api.reviews(filter==='ALL'?undefined:filter).then(setReviews).catch(()=>{}); },[filter]);
  return (<div className="wrap">
    <header><h1>PR Review Agent</h1><p className="sub">Installable GitHub App · inline PR reviews · risk score · repo-pattern context · custom rules via <code>.pr-agent.yaml</code></p>
    <p className="honest">Findings are advisory and do not replace human review. Reviews run with an LLM only when a key is configured; otherwise the summary and dashboard label them <b>RULES</b> (deterministic checks, not AI).</p></header>
    {error && <div className="err">{error}</div>}
    {stats && <section className="cards">
      <div className="card"><b>{stats.totalReviews}</b><span>Reviews</span></div>
      <div className="card"><b>{stats.completed}</b><span>Completed</span></div>
      <div className="card"><b>{stats.repos}</b><span>Repos</span></div>
      <div className="card"><b>{stats.installations}</b><span>Installations</span></div>
      {Object.entries(stats.findingsBySeverity).map(([k,v])=><div className="card" key={k}><b>{v}</b><span>{k}</span></div>)}
    </section>}
    <section><h2>Installations</h2>{installs.length===0? <p className="muted">No installations yet — install the GitHub App on a repo to begin (see docs/GITHUB-APP-SETUP.md).</p>
      : installs.map(i=><div className="row" key={i.id}><b>{i.accountLogin}</b><span>{i.repos.join(', ')||'no repos selected'}</span></div>)}</section>
    <section><h2>Reviews</h2>
      <div className="filters">{SEV.map(s=><button key={s} className={filter===s?'on':''} onClick={()=>setFilter(s)}>{s}</button>)}</div>
      {reviews.length===0? <p className="muted">No reviews yet. Open a pull request on an installed repo.</p>
      : reviews.map(r=>(<div className="row clickable" key={r.id} onClick={()=>setSelected(r)}>
          <b>{r.repo} #{r.prNumber}</b><span>{r.prTitle}</span>
          <em className={`pill ${r.status.toLowerCase()}`}>{r.status}</em>
          <em className="pill">{r.scoringMode}</em>
          {r.riskScore!==null && <em className="pill">Risk {r.riskScore}/100</em>}
          <span>{r.findings.length} findings</span></div>))}
    </section>
    {selected && <section className="detail"><h2>{selected.repo} #{selected.prNumber} — findings</h2>
      <button onClick={()=>setSelected(null)}>Close</button>
      {selected.errorMessage && <div className="err">{selected.errorMessage}</div>}
      {selected.findings.map(f=>(<div className="finding" key={f.id}>
        <b className={`sev ${f.severity.toLowerCase()}`}>{f.severity}</b> <code>{f.filePath}{f.line?`:${f.line}`:''}</code> · {f.category}
        <p>{f.message}</p>{f.suggestedFix && <pre>{f.suggestedFix}</pre>}
        {f.patternReference && <p className="muted">{f.patternReference}</p>}</div>))}
    </section>}
    <footer className="muted">Built by Vamshi Kasarla · Java 21 / Spring Boot · PostgreSQL + pgvector-ready · React/TypeScript</footer>
  </div>); }
