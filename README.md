# PR Review Agent

An **installable GitHub App** that reviews pull requests like a senior engineer:
inline comments anchored to the exact changed lines, a risk-scored PR summary,
repo-pattern context retrieved from the codebase itself, and per-repo custom
rules — built with Java 21 / Spring Boot, PostgreSQL, and React/TypeScript.

By [Vamshi Kasarla](https://vamshikasarla.netlify.app) · DealFlow · CloudPilot

## Live

- **App:** https://vamshi-pr-review-agent.netlify.app
- **API:** https://pr-review-agent-api-0b1j.onrender.com
- Free-tier services sleep when idle, so the first request after a quiet
  period can take about a minute to wake.

## How it works
1. Install the GitHub App on a repo (see `docs/GITHUB-APP-SETUP.md`).
2. Open / update a PR → GitHub sends a signed webhook (`opened`, `synchronize`, `reopened`).
3. The receiver verifies `X-Hub-Signature-256`, dedupes by delivery ID, stores a job, returns 202.
4. Async pipeline: fetch diff → split by file, skip lock/generated/binary files → apply the repo's
   `.pr-agent.yaml` (ignored paths, severity overrides, disabled checks, min severity) →
   per-file review → store findings → post **one** GitHub review with inline comments
   (GitHub *suggestion* blocks where a fix is known) and a summary with a transparent risk score.
5. `synchronize` pushes trigger a fresh re-review automatically.

## Review engine — honest modes
- **LLM mode** (`LLM_API_KEY` set): per-file passes behind an `LlmAdapter` interface
  (the live deployment uses Google Gemini; swap providers without touching review logic),
  strict rubric: correctness, null safety, N+1, transaction boundaries, security, missing tests.
- **RULES mode** (no key): a deterministic static-checks engine. Every surface — DB
  `scoring_mode`, PR summary, dashboard — labels these results **RULES**, never AI.

## Repo learning
Chunks of the repo are indexed into PostgreSQL (`repo_chunks`). The schema is
**pgvector-ready**: on servers with the extension (Neon does), add the vector
column per the note in `V1__init.sql` and enable `EMBEDDING_ENABLED=true`.
Until then retrieval uses a **file-sampling / keyword fallback** over the same
chunks, and findings cite retrieved pattern context. Both modes are labelled
honestly in code and docs — no claim of semantic search while sampling is active.

## Dashboard
React/TypeScript with **GitHub OAuth sign-in** (live): installations & repos,
review list with severity filters, finding detail, per-severity stats.

## Run locally
```bash
cp .env.example .env   # fill what you have; empty LLM key = RULES mode
docker compose up db   # or any local Postgres
cd backend && mvn spring-boot:run
cd frontend && npm install && npm run dev
```

## Tests
Backend: JUnit 5 — webhook signature, diff line mapping, rules engine, YAML
config, risk scoring, chunking, plus a Spring/H2 API test. Frontend: `npm run build`.

## Honesty notes
- Findings are advisory; they do not replace human review, and review quality in LLM mode is model-dependent.
- Deployed and live (links above); the GitHub App is registered and installed on the owner's CloudPilot and DealFlow repositories.
