import { useSyncExternalStore } from 'react'

/** Addresses live behind the #, because the comments on GitHub link to #/reviews/12 and any web server can serve that. */
export type Route = { example: boolean; page: string; id: string; query: URLSearchParams }

export function parse(hash: string): Route | null {
  if (!hash.startsWith('#/')) return null
  const [path, query] = hash.slice(2).split('?')
  const parts = path.split('/')
  const example = parts[0] === 'example'
  if (example) parts.shift()
  // The first version of the app had one page, with this name.
  const page = !parts[0] || parts[0] === 'dashboard' ? 'reviews' : parts[0]
  return { example, page, id: parts[1] ?? '', query: new URLSearchParams(query) }
}

export const useHash = () => useSyncExternalStore((changed) => {
  window.addEventListener('hashchange', changed)
  return () => window.removeEventListener('hashchange', changed)
}, () => window.location.hash)

/** Goes on without a new step in the browser's history, for filters and for moving on by itself. */
export function replace(hash: string) {
  history.replaceState(null, '', hash)
  window.dispatchEvent(new HashChangeEvent('hashchange'))
}
