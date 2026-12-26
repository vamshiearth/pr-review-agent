import { checkChange, checkFile } from '../review/checks'
import type { Code, Draft, Finding, Repository, Review, ReviewDetail, Trace } from '../review/types'
import { countsOf, riskOf } from '../review/types'
import { ApiError } from './api'
import type { Api } from './api'

/** Made-up pull requests, so that everybody can look around. The remarks of the fixed checks are real: they run right here. */
type File = { path: string; status?: string; patch: string; ai?: boolean }
type Seed = {
  id: number; repo: string; number: number; title: string; author: string; hours: number; state?: Review['state']; seconds: number
  files: File[]; thinks?: Omit<Draft, 'suggestedFix'>[]; fixed?: Trace['fixed']; before?: { id: number; risk: number; hours: number }[]; failure?: string
}

const SEEDS: Seed[] = [
  {
    id: 118, repo: 'corner-shop/orders', number: 64, title: 'Search orders by customer name', author: 'maya-r', hours: 0.4, seconds: 21,
    files: [
      { path: 'src/main/java/shop/orders/OrderSearch.java', status: 'added', ai: true, patch: `@@ -0,0 +1,27 @@
+package shop.orders;
+
+import org.springframework.jdbc.core.JdbcTemplate;
+import org.springframework.stereotype.Component;
+
+import java.util.List;
+
+@Component
+public class OrderSearch {
+    private final JdbcTemplate jdbc;
+    private final CustomerRepository customerRepository;
+
+    public OrderSearch(JdbcTemplate jdbc, CustomerRepository customerRepository) {
+        this.jdbc = jdbc;
+        this.customerRepository = customerRepository;
+    }
+
+    public List<Order> byCustomer(String name, int page) {
+        String sql = "SELECT * FROM orders WHERE customer_name LIKE '%" + name + "%'";
+        List<Order> orders = jdbc.query(sql, Order::fromRow);
+        for (Order order : orders) {
+            order.setCustomer(customerRepository.findById(order.getCustomerId()).get());
+        }
+        int from = page * 20;
+        return orders.subList(from, from + 20);
+    }
+}` },
      { path: 'src/main/java/shop/orders/OrderController.java', status: 'modified', ai: true, patch: `@@ -18,8 +18,14 @@ public class OrderController {
     private final OrderService orders;
+    private final OrderSearch search;
 
-    public OrderController(OrderService orders) {
+    public OrderController(OrderService orders, OrderSearch search) {
         this.orders = orders;
+        this.search = search;
     }
 
+    @GetMapping("/orders/search")
+    public List<Order> search(@RequestParam String customer, @RequestParam(defaultValue = "0") int page) {
+        return search.byCustomer(customer, page);
+    }
+
     @GetMapping("/orders/{id}")` },
    ],
    thinks: [{ filePath: 'src/main/java/shop/orders/OrderSearch.java', line: 25, severity: 'WARNING', category: 'CORRECTNESS', message: 'subList throws when fewer than 20 orders are left, so the last page always fails. Limit the end to orders.size(), or let the database do the paging.' }],
    before: [{ id: 112, risk: 81, hours: 3 }],
    fixed: [{ filePath: 'src/main/java/shop/orders/OrderSearch.java', line: 20, severity: 'WARNING', category: 'CORRECTNESS', message: 'The error disappears here, so nobody will know that it happened. Log it or handle it.' }],
  },
  {
    id: 117, repo: 'corner-shop/storefront', number: 212, title: 'Show delivery notes on the order page', author: 'tobias-k', hours: 2.2, seconds: 14,
    files: [
      { path: 'src/pages/OrderPage.tsx', status: 'modified', ai: true, patch: `@@ -31,10 +31,16 @@ export function OrderPage({ id }: { id: string }) {
   const order = useOrder(id)
   if (!order) return <Spinner />
 
   return (
     <Page title={\`Order \${order.number}\`}>
       <Items items={order.items} />
+      {order.note && (
+        <section>
+          <h2>Note for the driver</h2>
+          <p dangerouslySetInnerHTML={{ __html: order.note }} />
+        </section>
+      )}
       <Total amount={order.total} />
     </Page>
   )` },
      { path: 'src/pages/OrderPage.test.tsx', status: 'modified', ai: true, patch: `@@ -22,3 +22,8 @@ test('shows every item', () => {
   expect(screen.getAllByRole('listitem')).toHaveLength(3)
 })
+
+test('shows the note for the driver', () => {
+  render(<OrderPage id="7" />)
+  expect(screen.getByText('Leave it at the back door')).toBeVisible()
+})` },
    ],
  },
  {
    id: 116, repo: 'corner-shop/orders', number: 63, title: 'Retry the payment when the bank doesn’t answer', author: 'lin-w', hours: 5.5, seconds: 26,
    files: [
      { path: 'src/main/java/shop/payments/PaymentClient.java', status: 'modified', ai: true, patch: `@@ -40,9 +40,19 @@ public class PaymentClient {
 
     public Receipt charge(Invoice invoice) {
-        return bank.charge(invoice.id(), invoice.amount());
+        for (int attempt = 1; attempt <= 3; attempt++) {
+            try {
+                return bank.charge(invoice.id(), invoice.amount());
+            } catch (TimeoutException e) {
+                log.warn("The bank did not answer, attempt {}", attempt);
+            }
+        }
+        throw new PaymentFailedException(invoice.id());
     }` },
      { path: 'src/test/java/shop/payments/PaymentClientTest.java', status: 'modified', ai: true, patch: `@@ -28,4 +28,11 @@ class PaymentClientTest {
     }
+
+    @Test
+    void asksAgainAfterATimeout() {
+        when(bank.charge(any(), any())).thenThrow(new TimeoutException()).thenReturn(RECEIPT);
+        assertThat(client.charge(INVOICE)).isEqualTo(RECEIPT);
+    }
 }` },
    ],
    thinks: [{ filePath: 'src/main/java/shop/payments/PaymentClient.java', line: 44, severity: 'BLOCKER', category: 'CORRECTNESS', message: 'A timeout doesn’t mean that the bank did nothing. The first try may have gone through, and then the customer pays twice. Send the same idempotency key with every attempt.' }],
  },
  {
    id: 114, repo: 'corner-shop/reports', number: 18, title: 'Monthly sales as a spreadsheet', author: 'maya-r', hours: 21, seconds: 9,
    files: [
      { path: 'reports/monthly.py', status: 'added', patch: `@@ -0,0 +1,14 @@
+import csv
+
+
+def write(month, path):
+    rows = db.execute(f"SELECT * FROM sales WHERE month = '{month}'")
+    with open(path, "w", newline="") as file:
+        out = csv.writer(file)
+        for row in rows:
+            shop = client.get(f"/shops/{row.shop_id}")
+            out.writerow([shop["name"], row.total])
+    try:
+        upload(path)
+    except Exception:
+        pass` },
      { path: 'reports/settings.py', status: 'modified', patch: `@@ -3,3 +3,4 @@
 TIMEZONE = "Europe/Amsterdam"
 CURRENCY = "EUR"
+UPLOAD_TOKEN = "up_live_7f3a91c2"` },
    ],
  },
  {
    id: 113, repo: 'corner-shop/storefront', number: 210, title: 'Remember the last delivery address', author: 'lin-w', hours: 27, state: 'MERGED', seconds: 12,
    files: [
      { path: 'src/checkout/address.ts', status: 'added', ai: true, patch: `@@ -0,0 +1,9 @@
+const KEY = 'checkout.address'
+
+export const remember = (address: Address) => localStorage.setItem(KEY, JSON.stringify(address))
+
+export function lastAddress(): Address | null {
+  const saved = localStorage.getItem(KEY)
+  if (!saved) return null
+  return JSON.parse(saved) as Address
+}` },
      { path: 'src/checkout/address.test.ts', status: 'added', ai: true, patch: `@@ -0,0 +1,6 @@
+import { lastAddress, remember } from './address'
+
+test('gives back what was saved', () => {
+  remember(HOME)
+  expect(lastAddress()).toEqual(HOME)
+})` },
    ],
    before: [{ id: 109, risk: 10, hours: 30 }],
    fixed: [{ filePath: 'src/checkout/address.ts', line: 6, severity: 'WARNING', category: 'NULL_SAFETY', message: 'On a first visit nothing is saved, and JSON.parse(null) gives null where the page expects an address.' }],
  },
  {
    id: 107, repo: 'corner-shop/orders', number: 61, title: 'Close the shop on public holidays', author: 'tobias-k', hours: 74, state: 'MERGED', seconds: 17,
    files: [
      { path: 'src/main/java/shop/calendar/Holidays.java', status: 'added', ai: true, patch: `@@ -0,0 +1,10 @@
+package shop.calendar;
+
+public class Holidays {
+    public boolean isOpen(LocalDate day, String country) {
+        if (country == "NL") {
+            return !DUTCH.contains(day);
+        }
+        return true;
+    }
+}` },
      { path: 'src/test/java/shop/calendar/HolidaysTest.java', status: 'added', ai: true, patch: '@@ -0,0 +1,3 @@\n+class HolidaysTest {\n+    // king’s day, christmas and an ordinary tuesday\n+}' },
    ],
  },
  {
    id: 101, repo: 'corner-shop/reports', number: 17, title: 'Move all reports to the new server', author: 'maya-r', hours: 150, state: 'CLOSED', seconds: 3, files: [],
    failure: 'GitHub didn’t let the app read this pull request. Check that the app is still installed.',
  },
]

const HOUR = 3_600_000
const start = Date.now()
const time = (hours: number) => new Date(start - hours * HOUR).toISOString()
const sha = (id: number) => ((id * 2654435761) % 0xffffffff).toString(16).padStart(8, 'a').slice(0, 7)

function findingsOf(seed: Seed): Finding[] {
  const files = seed.files.map(({ path, patch }) => ({ path, patch }))
  const fixedChecks = [...files.flatMap((file) => checkFile(file)), ...checkChange(files)]
  const ai = (seed.thinks ?? []).map((finding) => ({ ...finding, suggestedFix: null }))
  const order = { BLOCKER: 0, WARNING: 1, NIT: 2 }
  return [...ai.map((finding) => ({ ...finding, engine: 'LLM' as const })), ...fixedChecks.map((finding) => ({ ...finding, engine: 'RULES' as const }))]
    .map((finding, i) => ({ ...finding, id: seed.id * 100 + i, carried: seed.id === 118 && finding.category === 'N_PLUS_ONE' }))
    .sort((a, b) => order[a.severity] - order[b.severity])
}

function rowOf(seed: Seed): Review {
  const ai = seed.files.filter((file) => file.ai).length
  return {
    id: seed.id, repo: seed.repo, isPrivate: seed.repo.endsWith('reports'), number: seed.number, title: seed.title, author: seed.author, url: null, state: seed.state ?? 'OPEN',
    status: seed.failure ? 'FAILED' : 'DONE', engine: ai === 0 ? 'RULES' : ai === seed.files.length ? 'LLM' : 'MIXED', risk: seed.failure ? null : riskOf(findingsOf(seed)), error: seed.failure ?? null,
    headSha: sha(seed.id), files: seed.files.length, aiFiles: ai, createdAt: time(seed.hours), startedAt: time(seed.hours - 1 / 3600), finishedAt: time(seed.hours - seed.seconds / 3600),
  }
}

function detailOf(seed: Seed, rerun: Review | null): ReviewDetail {
  const row = rerun ?? rowOf(seed)
  const done = row.status === 'DONE'
  const findings = done ? findingsOf(seed) : []
  const ai = row.aiFiles ?? 0
  const history = [row, ...(rerun ? [rowOf(seed)] : []), ...(seed.before ?? []).map((old) => ({ ...rowOf(seed), id: old.id, risk: old.risk, headSha: sha(old.id), createdAt: time(old.hours) }))]
  return {
    review: row, counts: countsOf(findings), findings, configProblems: [], canRerun: row.state === 'OPEN' && !['QUEUED', 'RUNNING'].includes(row.status), history,
    coverage: done ? { reviewedFiles: seed.files.length, llmFiles: ai, rulesFiles: seed.files.length - ai, fallbackFiles: seed.files.length - ai, percent: Math.round((ai / seed.files.length) * 100), attempts: 1, retries: 0 } : null,
    trace: done ? {
      llmConfigured: true, eligibleFiles: seed.files.length, requests: 1, fixed: rerun ? [] : seed.fixed ?? [],
      files: seed.files.map((file) => ({ path: file.path, engine: file.ai ? 'LLM' : 'RULES', attempts: 1, elapsedMs: seed.seconds * 800, providerMs: file.ai ? seed.seconds * 780 : 310, httpStatus: file.ai ? 200 : 429, failure: file.ai ? null : 'HTTP_ERROR', group: 1, reader: 'Claude' })),
      timingsMs: { queue: 900, config: 210, diff: 430, analysis: seed.seconds * 800, persistence: 60, post: 720, total: seed.seconds * 1000 },
    } : null,
  }
}

const runs = new Map<number, { seed: Seed; at: number }>()
let nextId = 119
function runOf(id: number): Review | null {
  const run = runs.get(id)
  if (!run) return null
  const passed = Date.now() - run.at
  const status = passed < 1300 ? 'QUEUED' : passed < 4600 ? 'RUNNING' : 'DONE'
  const at = new Date(run.at).toISOString()
  return { ...rowOf(run.seed), id, status, risk: status === 'DONE' ? riskOf(findingsOf(run.seed)) : null, createdAt: at, startedAt: status === 'QUEUED' ? null : at, finishedAt: status === 'DONE' ? new Date(run.at + 4600).toISOString() : null }
}
const newest = (seed: Seed) => { const [id] = [...runs].filter(([, run]) => run.seed === seed).map(([key]) => key).sort((a, b) => b - a); return id ? runOf(id)! : rowOf(seed) }
const seedOf = (id: number) => {
  const seed = runs.get(id)?.seed ?? SEEDS.find((one) => one.id === id || one.before?.some((old) => old.id === id))
  if (!seed) throw new ApiError(404, 'There is no such example.')
  return seed
}

export const example: Api = {
  example: true,
  status: async () => ({ ai: { on: true, name: 'Claude', model: 'example', restingSeconds: 0 }, waiting: 0, signIn: true, installUrl: 'https://github.com/apps/vamshi-pr-review-agent/installations/new', example: 'corner-shop' }),
  me: async () => null,
  reviews: async ({ repo, q, severity, before }) => (before ? [] : SEEDS)
    .map((seed) => ({ review: newest(seed), counts: countsOf(newest(seed).status === 'DONE' ? findingsOf(seed) : []) }))
    .filter(({ review, counts }) => (!repo || review.repo === repo) && (!q || `${review.title} ${review.repo} ${review.number} ${review.author}`.toLowerCase().includes(q.toLowerCase()))
      && (!severity || counts.blockers > 0 || severity !== 'BLOCKER' && counts.warnings > 0 || severity === 'NIT' && counts.nits > 0)),
  review: async (id) => detailOf(seedOf(id), runOf(id)),
  code: async (id): Promise<Code[]> => seedOf(id).files.map(({ path, status, patch }) => ({ path, status: status ?? 'modified', patch })),
  rerun: async (id) => { runs.set(nextId, { seed: seedOf(id), at: Date.now() }); return { id: nextId++ } },
  repositories: async (): Promise<Repository[]> => ['corner-shop/orders', 'corner-shop/storefront', 'corner-shop/reports'].map((name, i) => {
    const seeds = SEEDS.filter((seed) => seed.repo === name && !seed.failure)
    const open = seeds.filter((seed) => !seed.state)
    return {
      id: i + 1, name, isPrivate: name.endsWith('reports'), account: 'corner-shop', defaultBranch: 'main', configProblems: [], reviews: [34, 51, 12][i], openPullRequests: open.length,
      config: ['min_severity: NIT\nseverity_overrides:\n  MISSING_TEST: WARNING\nignored_paths:\n  - "db/migration/**"\nguidelines:\n  - Money is always BigDecimal\n', 'disabled_checks:\n  - TRANSACTION\n', null][i],
      lastReviewAt: time(seeds[0].hours), lastRisk: rowOf(seeds[0]).risk, open: countsOf(open.flatMap(findingsOf)),
    }
  }),
  installations: async () => [{ id: 1, accountLogin: 'corner-shop', suspended: false, repos: ['corner-shop/orders', 'corner-shop/storefront', 'corner-shop/reports'] }],
  insights: async (days) => {
    // A month that looks like a month: more on weekdays, and calmer towards the end.
    const reviews = []
    for (let i = 0, day = 0; day < days; day += 0.55 + ((i * 7) % 5) * 0.21, i++) {
      if (new Date(start - day * 24 * HOUR).getDay() % 6 === 0) continue
      const files = 1 + ((i * 11) % 14)
      reviews.push({ id: 100 - i, repo: `corner-shop/${['orders', 'storefront', 'reports'][i % 3]}`, number: 200 - i, at: time(day * 24 + 2), risk: [0, 13, 35, 10, 0, 60, 3, 23, 81, 10, 0, 45][i % 12], files, aiFiles: i % 9 === 4 ? 0 : files, seconds: 8 + files * 2 })
    }
    const n = reviews.length
    return { days, reviews, categories: ([['SECURITY', 'BLOCKER', 0.3], ['CORRECTNESS', 'WARNING', 0.9], ['CORRECTNESS', 'BLOCKER', 0.2], ['NULL_SAFETY', 'WARNING', 0.6], ['N_PLUS_ONE', 'WARNING', 0.42], ['MISSING_TEST', 'NIT', 0.38], ['STYLE', 'NIT', 0.34], ['SECURITY', 'WARNING', 0.12], ['TRANSACTION', 'WARNING', 0.1]] as const).map(([category, severity, share]) => ({ category, severity, count: Math.ceil(n * share) })) }
  },
}
