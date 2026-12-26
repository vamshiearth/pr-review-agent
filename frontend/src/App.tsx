import { lazy, Suspense, useEffect, useState } from 'react'
import { setSession } from './app/api'
import { parse, replace, useHash } from './app/route'

const Home = lazy(() => import('./site/Home'))
const Shell = lazy(() => import('./app/Shell'))

/** GitHub sends people back with the result of signing in behind the #, where no server sees it. */
function arrived() {
  const result = /^#auth(-error)?=(.+)$/.exec(window.location.hash)
  if (!result) return ''
  if (!result[1]) setSession(decodeURIComponent(result[2]))
  replace('#/reviews')
  return result[1] ? result[2] : ''
}

export default function App() {
  const [problem] = useState(arrived)
  const hash = useHash()
  const route = parse(hash)
  const site = !route
  useEffect(() => { if (site) document.title = 'PR Review Agent: a second reader for every pull request' }, [site])
  return <Suspense fallback={null}>{route ? <Shell route={route} problem={problem} /> : <Home />}</Suspense>
}
