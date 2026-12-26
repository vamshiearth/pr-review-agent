import type { ServiceStatus } from '../review/types'
import { Score } from '../review/Score'
import { fromYaml, isDefault } from '../review/rules'
import { ago, count } from '../ui/hooks'
import { signIn, useApi, useData, useSession } from './api'
import { Found, Loading, PageHead, Trouble, useLink } from './parts'

export function Repositories({ status }: { status?: ServiceStatus }) {
  const api = useApi()
  const session = useSession()
  const link = useLink()
  const { data, error, loading, reload } = useData('repositories', (from) => from.repositories())
  const { data: installations } = useData('installations', (from) => from.installations())
  const suspended = installations?.filter((installation) => installation.suspended) ?? []
  const accounts = [...new Set(data?.map((repo) => repo.account))]
  const mine = session || api.example

  return (
    <>
      <PageHead title="Repositories">{status && mine && <a className="button plain small" href={status.installUrl}>Add or remove on GitHub</a>}</PageHead>
      {suspended.map((installation) => <p className="note" key={installation.id}>The app is suspended for {installation.accountLogin}, so it reads nothing there. You can turn it on again in GitHub’s settings, under Applications.</p>)}
      {error && !data && <div className="sheet"><Trouble error={error} retry={reload} /></div>}
      {loading && <div className="sheet"><Loading /></div>}
      {data?.length === 0 && (
        <div className="sheet empty"><h2>No repository yet.</h2><p>{session ? 'Choose the repositories that the app may read. You can change that at any time.' : 'Sign in to see your repositories, or add the app first.'}</p>
          <p className="actions">{status && <a className="button" href={status.installUrl}>Choose repositories</a>}{!session && <button type="button" className="button plain" onClick={signIn}>Sign in with GitHub</button>}</p></div>
      )}
      {accounts.map((account) => (
        <section key={account} className="account">
          {accounts.length > 1 && <h2>{account}</h2>}
          <ul className="sheet repositories">
            {data!.filter((repo) => repo.account === account).map((repo) => (
              <li key={repo.id}>
                <Score risk={repo.reviews ? repo.lastRisk : null} size={44} />
                <div className="review-title"><a href={link(`reviews?repo=${encodeURIComponent(repo.name)}`)}><strong>{repo.name}</strong></a>
                  <small>{repo.isPrivate && 'Private. '}{repo.lastReviewAt ? `${count(repo.reviews, 'review')}, the last one ${ago(repo.lastReviewAt)}` : 'No review yet. Open a pull request to get one.'}</small></div>
                <div className="review-found">{repo.openPullRequests > 0 ? <><small>In {count(repo.openPullRequests, 'open pull request')}</small><Found counts={repo.open} /></> : <span className="quiet">No open pull request</span>}</div>
                <a className="link" href={link(`rules?repo=${encodeURIComponent(repo.name)}`)}>{repo.configProblems.length ? 'Fix its rules' : isDefault(fromYaml(repo.config)) ? 'Set house rules' : 'House rules'}</a>
              </li>
            ))}
          </ul>
        </section>
      ))}
    </>
  )
}
