import { Moon, Sun } from 'lucide-react'
import { useEffect, useState } from 'react'
import { Logo } from '../ui/Pen'
import { ApiContext, server, signIn, signOut, useData, useSession, useWaking } from './api'
import { example } from './example'
import { Insights } from './Insights'
import { useLink } from './parts'
import { Repositories } from './Repositories'
import { Reviews } from './Reviews'
import { ReviewPage } from './ReviewPage'
import { Rules } from './Rules'
import type { Route } from './route'
import '../review/review.css'
import './app.css'

const PAGES = [['reviews', 'Reviews'], ['repositories', 'Repositories'], ['rules', 'House rules'], ['insights', 'Insights']] as const
const SIGN_IN_PROBLEMS: Record<string, string> = {
  off: 'Signing in is not set up on this server.',
  cancelled: 'You cancelled signing in. Nothing was changed.',
  expired: 'That took too long, so the sign-in ran out. Please try again.',
  failed: 'GitHub didn’t answer as expected. Please try again.',
}

export default function Shell({ route, problem }: { route: Route; problem: string }) {
  return <ApiContext value={route.example ? example : server}><App route={route} problem={problem} /></ApiContext>
}

function useTheme() {
  const [theme, setTheme] = useState(() => {
    let saved: string | null = null
    try { saved = localStorage.getItem('pr-review-agent.theme') } catch { /* then the system decides */ }
    return saved ?? (window.matchMedia('(prefers-color-scheme: dark)').matches ? 'dark' : 'light')
  })
  useEffect(() => {
    document.documentElement.dataset.theme = theme
    // The website itself is always daylight.
    return () => { delete document.documentElement.dataset.theme }
  }, [theme])
  const change = () => {
    const next = theme === 'dark' ? 'light' : 'dark'
    try { localStorage.setItem('pr-review-agent.theme', next) } catch { /* it lasts as long as the page */ }
    setTheme(next)
  }
  return [theme, change] as const
}

function App({ route, problem }: { route: Route; problem: string }) {
  const session = useSession()
  const waking = useWaking()
  const link = useLink()
  const [theme, changeTheme] = useTheme()
  const { data: status } = useData('status', (api) => api.status(), () => 120_000)
  const { data: me } = useData('me', (api) => api.me())
  const { page, id, query } = route
  const known = PAGES.find(([name]) => name === page)
  const title = known?.[1] ?? 'Not found'

  useEffect(() => { document.title = `${title} · PR Review Agent` }, [title])
  useEffect(() => { window.scrollTo(0, 0) }, [page, id])

  return (
    <div className="app">
      <a className="skip" href="#content" onClick={(event) => { event.preventDefault(); document.getElementById('content')?.focus() }}>Skip to the content</a>
      <header className="bar">
        <a href="#" className="home" aria-label="PR Review Agent, start page"><Logo /></a>
        <nav aria-label="Main">{PAGES.map(([name, text]) => <a key={name} href={link(name)} aria-current={name === page ? 'page' : undefined}>{text}</a>)}</nav>
        <div className="bar-end">
          <button type="button" className="icon" onClick={changeTheme} aria-label={theme === 'dark' ? 'Use light colours' : 'Use dark colours'}>{theme === 'dark' ? <Sun size={19} /> : <Moon size={19} />}</button>
          {session && !route.example
            ? <details className="me"><summary aria-label="Your account">{me ? <img src={me.avatarUrl} alt="" width="32" height="32" /> : <span className="nobody" />}</summary>
                <div className="sheet"><p>{me?.name || me?.login}</p><button type="button" className="link" onClick={() => signOut()}>Sign out</button></div></details>
            : status?.signIn !== false && <button type="button" className="button small" onClick={signIn}><span>Sign in<span className="wide-only"> with GitHub</span></span></button>}
        </div>
      </header>

      <main id="content" tabIndex={-1}>
        {problem && <p className="note" role="alert">{SIGN_IN_PROBLEMS[problem] ?? SIGN_IN_PROBLEMS.failed}</p>}
        {route.example
          ? <p className="note">These pull requests are made up, so that you can look around. <a className="link" href={status?.installUrl}>Add the app</a> to see your own.</p>
          : !session && status && page !== 'rules' && <p className="note">You’re looking at the public reviews of {status.example}. {status.signIn && <><button type="button" className="link" onClick={signIn}>Sign in</button> to see your own.</>}</p>}
        {waking && !route.example && <p className="note waking" role="status">The server was asleep, because nobody used it for a while. It takes up to a minute to wake up.</p>}

        {page === 'reviews' && (id
          ? <ReviewPage key={`${route.example} ${id}`} id={Number(id) || 0} />
          : <Reviews query={query} status={status} />)}
        {page === 'repositories' && <Repositories status={status} />}
        {page === 'rules' && <Rules query={query} />}
        {page === 'insights' && <Insights query={query} />}
        {!known && <div className="sheet empty"><h2>There is no such page.</h2><p className="actions"><a className="button" href={link('reviews')}>Go to the reviews</a></p></div>}
      </main>
    </div>
  )
}
