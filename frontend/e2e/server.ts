import type { Page, Route } from '@playwright/test'

/** A stand-in for the server, with one repository and three pull requests. */
export const PATCH = `@@ -8,3 +8,6 @@ public class Orders {
     private final Jdbc jdbc;
+    List<Order> byName(String name) {
+        return jdbc.query("SELECT * FROM orders WHERE name = '" + name + "'");
+    }
 
     Order byId(long id) {`
const row = (id: number, more: object = {}) => ({
  id, repo: 'acme/shop', isPrivate: false, number: id, title: `Change number ${id}`, author: 'sam', url: `https://github.com/acme/shop/pull/${id}`, state: 'OPEN', status: 'DONE', engine: 'LLM',
  risk: 25, error: null, headSha: `abcdef${id}`, files: 1, aiFiles: 1, createdAt: new Date(Date.now() - id * 3_600_000).toISOString(), startedAt: null, finishedAt: null, ...more,
})
const finding = { id: 1, filePath: 'src/Orders.java', line: 10, severity: 'BLOCKER', category: 'SECURITY', message: 'This SQL is glued together from text.', suggestedFix: null, engine: 'RULES', carried: false }

export type Server = { asked: string[]; answer: (path: string, reply: (route: Route) => unknown) => void }

export async function play(page: Page, { signedIn = false, empty = false } = {}): Promise<Server> {
  const asked: string[] = []
  const special = new Map<string, (route: Route) => unknown>()
  const reviews = empty ? [] : [
    { review: row(1), counts: { blockers: 1, warnings: 0, nits: 0 } },
    { review: row(2, { risk: 0, title: 'Clean up' }), counts: { blockers: 0, warnings: 0, nits: 0 } },
    { review: row(3, { status: 'RUNNING', risk: null }), counts: { blockers: 0, warnings: 0, nits: 0 } },
  ]
  if (signedIn) await page.addInitScript(() => localStorage.setItem('pr-review-agent.session', 'token-1'))
  await page.route(/\/(api|auth)\//, (route) => {
    const url = new URL(route.request().url())
    const path = url.pathname
    asked.push(`${route.request().method()} ${path}${url.search} ${route.request().headers().authorization ?? ''}`.trim())
    const reply = special.get(path)
    if (reply) return reply(route)
    const json = (body: unknown, status = 200) => route.fulfill({ status, contentType: 'application/json', body: JSON.stringify(body) })
    if (path === '/api/status') return json({ ai: { on: true, model: 'test', restingSeconds: 0 }, waiting: 0, signIn: true, signInAt: 'http://server.test/auth/github', installUrl: 'https://github.com/apps/test/installations/new', example: 'acme' })
    if (path === '/api/me') return json({ login: 'sam', name: 'Sam Doe', avatarUrl: 'data:image/gif;base64,R0lGODlhAQABAAAAACw=' })
    if (path === '/api/reviews') {
      const q = url.searchParams.get('q') ?? ''
      return json(reviews.filter(({ review, counts }) => review.title.toLowerCase().includes(q.toLowerCase()) && (url.searchParams.get('severity') !== 'BLOCKER' || counts.blockers > 0)))
    }
    if (path === '/api/reviews/1/code') return json([{ path: 'src/Orders.java', status: 'modified', patch: PATCH }])
    if (path === '/api/reviews/1/rerun') return json({ id: 4 }, 202)
    if (/^\/api\/reviews\/[134]$/.test(path)) {
      const id = Number(path.at(-1))
      const running = id !== 1
      return json({
        review: row(id, running ? { status: 'RUNNING', risk: null } : {}), counts: { blockers: running ? 0 : 1, warnings: 0, nits: 0 }, findings: running ? [] : [finding],
        coverage: running ? null : { reviewedFiles: 1, llmFiles: 1, rulesFiles: 0, fallbackFiles: 0, percent: 100, attempts: 1, retries: 0 },
        trace: running ? null : { llmConfigured: true, eligibleFiles: 1, files: [{ path: 'src/Orders.java', engine: 'LLM', attempts: 1, elapsedMs: 900, providerMs: 800, httpStatus: 200, failure: null, group: 1 }], timingsMs: { total: 4200, analysis: 3000 }, requests: 1, fixed: [] },
        history: [row(1)], configProblems: [], canRerun: signedIn,
      })
    }
    if (path === '/api/repositories') return json(empty ? [] : [{ id: 1, name: 'acme/shop', isPrivate: false, account: 'acme', defaultBranch: 'main', config: 'min_severity: WARNING\n', configProblems: [], reviews: 2, openPullRequests: 3, lastReviewAt: reviews[0].review.createdAt, lastRisk: 25, open: { blockers: 1, warnings: 0, nits: 0 } }])
    if (path === '/api/installations') return json([])
    if (path === '/api/insights') return json({ days: 30, reviews: [], categories: [] })
    if (path === '/api/auth/logout') return route.fulfill({ status: 204 })
    return json({ status: 404, detail: 'There is no such review, or you can’t see it' }, 404)
  })
  return { asked, answer: (path, reply) => { special.set(path, reply) } }
}
