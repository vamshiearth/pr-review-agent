import { ReviewRow } from './ReviewRow';
import { useEffect, useState } from 'react'; import { api, AUTH_URL, Me, Review, Stats, Installation } from './api';
const SEV = ['ALL','BLOCKER','WARNING','NIT'];
const INSTALL_URL = 'https://github.com/apps/vamshi-pr-review-agent/installations/new';
const DEMO_URL = 'https://github.com/vamshiearth/CloudPilot/pull/4';
const REPO_URL = 'https://github.com/vamshiearth/pr-review-agent';

function AuthControl({user,onLogout}:{user:Me|null; onLogout:()=>void}){
  if(user) return (<span className="authchip">
    {user.avatarUrl && <img className="avatar" src={user.avatarUrl} alt=""/>}
    <b>{user.login}</b><button className="linkbtn" onClick={onLogout}>Sign out</button></span>);
  return <a className="btn small" href={AUTH_URL}>Sign in with GitHub</a>; }

function Nav({user,onLogout}:{user:Me|null; onLogout:()=>void}){
  return (<nav className="nav">
    <a className="wordmark" href="#/">PR Review Agent</a>
    <span className="navlinks"><a href="#features">Features</a><a href="#how">How it works</a><a href="#/dashboard">Dashboard</a></span>
    <AuthControl user={user} onLogout={onLogout}/>
  </nav>); }

const FEATURES: [string,string][] = [
  ['Inline reviews on exact lines','Findings are posted as review comments anchored to the changed lines, with the summary on the PR itself.'],
  ['Risk score 0–100','Every review carries one score: blocker 25 · warning 10 · nit 3. Low score, low worry.'],
  ['Re-review on push','Push a fix and the app reviews the new commits. Webhooks are idempotent, so duplicate deliveries never double-post.'],
  ['Custom rules','Drop a .pr-agent.yaml in your repo to tune which checks run, ignore paths, and set thresholds.'],
  ['Repo-pattern context','The repo is indexed (pgvector-ready) so findings can cite your existing patterns; without embeddings it falls back to keyword/file sampling — and says so.'],
  ['Suggested fixes','Where a fix is mechanical, the review includes replacement code you can apply directly.'],
  ['Live dashboard','Every installation, review, and finding in one place — the same data this site shows.'],
];
const STACK = ['Java 21','Spring Boot','PostgreSQL + pgvector (Neon)','React + TypeScript','Render','Netlify'];

function Landing({user,onLogout}:{user:Me|null; onLogout:()=>void}){
  return (<div className="wrap">
    <Nav user={user} onLogout={onLogout}/>
    <section className="hero">
      <h1>An installable GitHub App that reviews pull requests automatically.</h1>
      <p className="sub">Inline comments on exact lines, a PR summary with a 0–100 risk score, a re-review on every push, and custom rules via <code>.pr-agent.yaml</code>.</p>
      <div className="ctas">
        <a className="btn" href={INSTALL_URL}>Install the GitHub App</a>
        <a className="btn ghost" href={DEMO_URL}>See the live demo</a>
        <a className="btn ghost" href="#/dashboard">Open the dashboard</a>
      </div>
    </section>
    <section id="features"><h2>What it does</h2>
      <div className="features">{FEATURES.map(([t,d])=>(<div className="fcard" key={t}><h3>{t}</h3><p>{d}</p></div>))}
        <div className="fcard"><h3>See it on a real PR</h3><p>The demo pull request on CloudPilot carries live reviews from the bot, including the risk score.</p>
          <p><a href={DEMO_URL}>Open the demo PR →</a></p></div>
      </div>
    </section>
    <section id="how"><h2>How to use it</h2>
      <div className="steps">
        <div className="step"><b>1</b><h3>Install the app</h3><p>Install the GitHub App and choose the repositories it may review. Nothing else to configure.</p></div>
        <div className="step"><b>2</b><h3>Open a pull request</h3><p>Open or push to any pull request on an installed repo. The webhook fires the review automatically.</p></div>
        <div className="step"><b>3</b><h3>Read the review</h3><p>The bot posts inline comments and a summary with a risk score on the PR — and the run appears in the dashboard.</p></div>
      </div>
      <div className="modes"><h3>How the agent reviewed your files</h3>
        <p><b>LLM</b> means the model returned a valid review for every file analyzed.</p>
        <p><b>MIXED</b> means the agent ran static checks on files the model could not review.</p>
        <p><b>RULES</b> means static checks handled the review. The summary explains whether AI was disabled or unavailable.</p>
      </div>
    </section>
    <section><h2>Built with</h2>
      <div className="stack">{STACK.map(s=><span key={s}>{s}</span>)}</div>
    </section>
    <footer className="muted">Built by Vamshi Kasarla · <a href={REPO_URL}>Source on GitHub</a> · <a href="https://vamshikasarla.netlify.app">Portfolio</a>
      <br/>Findings are advisory and do not replace human review.</footer>
  </div>); }

function Dashboard({user,onLogout}:{user:Me|null; onLogout:()=>void}){
  const [reviews,setReviews]=useState<Review[]>([]); const [stats,setStats]=useState<Stats|null>(null);
  const [installs,setInstalls]=useState<Installation[]>([]); const [filter,setFilter]=useState('ALL');
  const [error,setError]=useState('');
  useEffect(()=>{ api.stats().then(setStats).catch(()=>setError('Backend not reachable — is the API running?'));
    api.installations().then(setInstalls).catch(()=>{}); },[]);
  useEffect(()=>{ api.reviews(filter==='ALL'?undefined:filter).then(setReviews).catch(()=>{}); },[filter]);
  return (<div className="wrap">
    <Nav user={user} onLogout={onLogout}/>
    <header><h1>PR Review Agent</h1><p className="sub">Installable GitHub App · inline PR reviews · risk score · repo-pattern context · custom rules via <code>.pr-agent.yaml</code></p>
    <p className="honest">AI coverage shows how many analyzed files received a valid model response. Open a review to see which files used static checks and how long each stage took. Findings are advisory.</p></header>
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
      : reviews.map(review => <ReviewRow key={review.id} review={review} />)}
    </section>
    <footer className="muted">Built by Vamshi Kasarla · Java 21 / Spring Boot · PostgreSQL + pgvector-ready · React/TypeScript</footer>
  </div>); }

export default function App(){
  const [user,setUser]=useState<Me|null>(null);
  const [token,setToken]=useState<string|null>(()=>localStorage.getItem('pragent_token'));
  const [view,setView]=useState(()=>location.hash.startsWith('#/dashboard')?'dashboard':'landing');
  useEffect(()=>{
    if(location.hash.startsWith('#auth=')){ const t=location.hash.slice('#auth='.length);
      localStorage.setItem('pragent_token',t); setToken(t); history.replaceState(null,'','#/'); }
    else if(location.hash==='#auth-error'){ history.replaceState(null,'','#/'); }
    const on=()=>setView(location.hash.startsWith('#/dashboard')?'dashboard':'landing');
    addEventListener('hashchange',on); return ()=>removeEventListener('hashchange',on); },[]);
  useEffect(()=>{ if(!token) return; api.me(token).then(u=>{ if(u) setUser(u);
    else { localStorage.removeItem('pragent_token'); setToken(null); } }); },[token]);
  const logout=()=>{ if(token) api.logout(token);
    localStorage.removeItem('pragent_token'); setToken(null); setUser(null); };
  return view==='dashboard'? <Dashboard key={token ?? 'public'} user={user} onLogout={logout}/> : <Landing user={user} onLogout={logout}/>;
}
