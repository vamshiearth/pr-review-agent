import { createContext, useCallback, useContext, useEffect, useRef, useState, useSyncExternalStore } from 'react'
import type { Code, Insights, Installation, Me, Repository, ReviewDetail, ReviewSummary, ServiceStatus } from '../review/types'

export type ReviewFilter = { repo?: string; q?: string; severity?: string; latest?: boolean; before?: number; limit?: number }
export type Api = {
  example: boolean
  status(): Promise<ServiceStatus>
  me(): Promise<Me | null>
  reviews(filter: ReviewFilter): Promise<ReviewSummary[]>
  review(id: number): Promise<ReviewDetail>
  code(id: number): Promise<Code[]>
  rerun(id: number): Promise<{ id: number }>
  repositories(): Promise<Repository[]>
  installations(): Promise<Installation[]>
  insights(days: number): Promise<Insights>
}

const BASE = (import.meta.env.VITE_API_BASE ?? '').replace(/\/$/, '')
const KEY = 'pr-review-agent.session'

/** A small value that parts of the page can watch. */
function store<T>(value: T) {
  const listeners = new Set<() => void>()
  return {
    get: () => value,
    set(next: T) { if (next !== value) { value = next; listeners.forEach((tell) => tell()) } },
    listen(tell: () => void) { listeners.add(tell); return () => { listeners.delete(tell) } },
  }
}
const useStore = <T,>(from: { get: () => T; listen: (tell: () => void) => () => void }) => useSyncExternalStore(from.listen, from.get)

// ---- who is signed in

function saved() { try { return localStorage.getItem(KEY) } catch { return null } }
const session = store<string | null>(saved())
export const useSession = () => useStore(session)
export function setSession(token: string | null) {
  try { if (token) localStorage.setItem(KEY, token); else localStorage.removeItem(KEY) } catch { /* A browser that keeps nothing forgets it with the page. */ }
  cache.clear()
  session.set(token)
}
/** Asking first also wakes a sleeping server, so nobody lands on the waiting page of its host. */
export async function signIn() {
  const status = await server.status().catch(() => null)
  window.location.href = status?.signInAt ?? `${BASE}/auth/github`
}
export async function signOut() {
  await call('/api/auth/logout', { method: 'POST' }).catch(() => {})
  setSession(null)
}

// ---- asking the server

export class ApiError extends Error {
  readonly status: number
  constructor(status: number, message: string) { super(message); this.status = status }
}
/** A free server sleeps when nobody uses it, and needs up to a minute to get up. */
const waking = store(false)
export const useWaking = () => useStore(waking)
const PATIENCE = 100_000
const wait = (ms: number) => new Promise((next) => setTimeout(next, ms))

async function call<T>(path: string, init: RequestInit = {}): Promise<T> {
  const start = Date.now()
  for (let tries = 1; ; tries++) {
    const token = session.get()
    const slow = setTimeout(() => waking.set(true), 3500)
    let response: Response | null = null
    try {
      response = await fetch(BASE + path, { ...init, headers: token ? { Authorization: `Bearer ${token}` } : {} })
    } catch { /* No connection, which is also what a sleeping server looks like. */ }
    clearTimeout(slow)
    if (response?.ok) {
      waking.set(false)
      return response.status === 204 || response.status === 202 && !response.headers.get('content-type')?.includes('json') ? undefined as T : response.json()
    }
    if (response?.status === 401 && token) {
      // The session is over. What everybody may see is still there.
      setSession(null)
      if (!init.method) continue
    }
    const asleep = !response || [502, 503, 504].includes(response.status) && !response.headers.get('content-type')?.includes('json')
    if (asleep && !init.method && navigator.onLine && Date.now() - start < PATIENCE) {
      waking.set(true)
      await wait(Math.min(1500 * tries, 5000))
      continue
    }
    waking.set(false)
    if (!response) throw new ApiError(0, navigator.onLine ? 'The server doesn’t answer.' : 'You’re not connected to the internet.')
    const problem = await response.json().catch(() => null) as { detail?: string } | null
    throw new ApiError(response.status, problem?.detail || `The server answered with an error (${response.status}).`)
  }
}

const query = (filter: Record<string, unknown>) => {
  const entries = Object.entries(filter).filter(([, value]) => value !== undefined && value !== '')
  return entries.length ? `?${new URLSearchParams(entries.map(([key, value]) => [key, String(value)]))}` : ''
}

export const server: Api = {
  example: false,
  status: () => call('/api/status'),
  me: () => (session.get() ? call('/api/me') : Promise.resolve(null)),
  reviews: (filter) => call(`/api/reviews${query(filter)}`),
  review: (id) => call(`/api/reviews/${id}`),
  code: (id) => call(`/api/reviews/${id}/code`),
  rerun: (id) => call(`/api/reviews/${id}/rerun`, { method: 'POST' }),
  repositories: () => call('/api/repositories'),
  installations: () => call('/api/installations'),
  insights: (days) => call(`/api/insights?days=${days}`),
}

export const ApiContext = createContext<Api>(server)
export const useApi = () => useContext(ApiContext)

// ---- data on the screen

const cache = new Map<string, unknown>()

/** Shows what is known at once, asks for the newest, and asks again every `poll` milliseconds while the page is looked at. */
export function useData<T>(key: string, load: (api: Api) => Promise<T>, poll: (data: T | undefined) => number = () => 0) {
  const api = useApi()
  const token = useSession()
  const name = `${api.example ? 'example' : token ?? ''} ${key}`
  const [state, setState] = useState<{ name: string; data?: T; error?: ApiError }>({ name, data: cache.get(name) as T | undefined })
  const current = state.name === name ? state : { name, data: cache.get(name) as T | undefined, error: undefined }
  const loader = useRef(load)
  const pace = useRef(poll)
  useEffect(() => { loader.current = load; pace.current = poll })
  const [round, setRound] = useState(0)
  const reload = useCallback(() => setRound((n) => n + 1), [])

  useEffect(() => {
    let gone = false
    let timer = 0
    const ask = async () => {
      let data = cache.get(name) as T | undefined
      if (document.visibilityState === 'visible') {
        try {
          data = await loader.current(api)
          if (gone) return
          cache.set(name, data)
          setState({ name, data })
        } catch (error) {
          if (gone) return
          setState({ name, data, error: error instanceof ApiError ? error : new ApiError(-1, 'Something went wrong on this page.') })
        }
      }
      const next = pace.current(data)
      if (next) timer = window.setTimeout(ask, next)
    }
    void ask()
    return () => { gone = true; clearTimeout(timer) }
  }, [api, name, round])

  return { data: current.data, error: current.error, loading: current.data === undefined && !current.error, reload }
}
