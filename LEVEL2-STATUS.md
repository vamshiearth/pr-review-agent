# PR Review Agent — Level 2 Status
*A log from December 12, 2026, before the first deployment. The app has since been registered, deployed and installed. The current state is in the [README](README.md#live).*

## Level 2 checklist — what was built
- ✅ **GitHub App architecture** — RS256 App JWT (`GitHubAppAuth`, jjwt), per-installation token exchange + caching, installation / installation_repositories / pull_request event handling. Registration is a manual owner step: exact values in `docs/GITHUB-APP-SETUP.md`.
- ✅ **Webhook receiver** — `POST /webhooks/github`, HMAC-SHA256 signature verification, delivery-ID dedup table (idempotent), 202-immediate + async processing.
- ✅ **Diff pipeline** — unified-diff parser mapping added lines to new-file line numbers; skips lock/generated/binary/vendor files; per-file truncation (`pragent.review.max-file-chars`, max 50 files).
- ✅ **True inline posting** — one GitHub Review per PR: inline comments anchored to exact added lines (Review API `path`/`line`/`side=RIGHT`), GitHub `suggestion` blocks when a fix exists, plus a risk-scored summary body (transparent formula: blocker 25 / warning 10 / nit 3, capped 100).
- ✅ **Review engine** — `LlmAdapter` interface + OpenAI-compatible adapter (strict rubric, JSON-only findings, malformed output tolerated per-file). **Fallback:** deterministic `RulesEngine` (hard-coded secrets, SQL concatenation, empty catch, debug output, `Optional.get()`, loop repository calls = N+1 heuristic, writes in controllers, missing tests). Fallback results are labelled `RULES` in DB, PR summary, and dashboard — never as AI.
- ✅ **Repo learning (pgvector-ready)** — `repo_chunks` schema + chunking indexer + `EmbeddingService` interface; Flyway migration enables pgvector when available and continues without it. **Active mode today: file-sampling / keyword retrieval fallback** (`PatternRetriever`), cited in findings. Vector column DDL is documented in `V1__init.sql`, not yet applied anywhere.
- ✅ **Custom rules** — `.pr-agent.yaml` parsed from the target repo (ignored_paths globs, severity_overrides, disabled_checks, min_severity); example at repo root.
- ✅ **Re-review on push** — `synchronize` (and `reopened`) create a fresh job.
- ✅ **Dashboard** — React/TypeScript: installations/repos, review list, severity filters, finding detail, per-repo/per-severity stats via `/api/insights`.
- ✅ **Stack** — Java 21 / Spring Boot 3.3.5, PostgreSQL + Flyway, React 18 / TypeScript / Vite. `.env.example` placeholders only; no secrets committed.

## Verification (real results, Dec 12, 2026)
- **Backend unit tests: 12/12 PASS** — WebhookSignatureVerifier (2), DiffParser (3), RulesEngine + RiskScorer (4), PrAgentConfig + chunking (3), run on JUnit Platform Console 1.10.3 against the real compiled sources.
- **Backend full compile: PASS** — all 31 main source files compiled with `javac` (Temurin 21).
- **Frontend build: PASS** — `tsc -b && vite build` succeeded (dist ~146 KB JS).
- ⚠️ **Not run locally: `mvn test` end-to-end and the SpringBootTest `DashboardApiTest`.** This sandbox blocks direct TCP from Java processes, so Maven cannot download the Spring dependency tree here (curl/Python work; Java does not — verified, re-checked Dec 12, 2026 evening). The 4 pure test classes were therefore compiled and run directly as above; `DashboardApiTest` is written and compiles only under a full Maven build.
- ✅ **CI added Dec 12, 2026 (commit 3796541):** `.github/workflows/ci.yml` runs the full `mvn -B test` (Java 21, including the 2 DashboardApiTest tests) plus the frontend build on every push to main and every PR. The first push to GitHub will therefore verify the complete suite automatically — no local `mvn test` needed from Vamshi.
- JDK 21 + Maven 3.9.9 were installed under `~/workspace/tools/` for this verification.

## Next steps on December 12, all done since
1. **Register the GitHub App** following `docs/GITHUB-APP-SETUP.md` (owner-only UI step). Bring back: App ID, the webhook secret he chose, and confirmation the private key `.pem` was generated. The key itself must go straight into the deploy platform's env vars — never into chat or git.
2. **LLM provider key** (optional but recommended) — an OpenAI-compatible API key to set as `LLM_API_KEY` at deploy time. Without it the product runs in honest RULES mode.
3. **Deploy (later step, not done):** create GitHub repo + push, Neon Postgres, Render backend, Netlify frontend (preview-first; Netlify credits rationed until Jan 5, 2027), then set the App's webhook URL to the live backend and install the App on DealFlow/CloudPilot for the demo.
