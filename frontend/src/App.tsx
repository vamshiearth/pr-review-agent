import { Nav, Landing } from './Landing';
import { ReviewRow } from './ReviewRow';
import { useEffect, useState } from 'react'; import { api, Me, Review, Stats, Installation } from './api';
const SEV = ['ALL','BLOCKER','WARNING','NIT'];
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
  useEffect(()=>{
    if(view==='landing' && location.hash.length>1) document.getElementById(location.hash.slice(1))?.scrollIntoView();
    else window.scrollTo(0,0);
  },[view]);
  const logout=()=>{ if(token) api.logout(token);
    localStorage.removeItem('pragent_token'); setToken(null); setUser(null); };
  return view==='dashboard'? <Dashboard key={token ?? 'public'} user={user} onLogout={logout}/> : <Landing user={user} onLogout={logout}/>;
}
