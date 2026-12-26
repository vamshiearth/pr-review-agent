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
6. A review cut off by a restart or a sleeping host is picked up again within a few minutes and
   posted once. See [interrupted reviews](docs/REVIEW-RELIABILITY.md#interrupted-reviews).

## Review modes and coverage

The GitHub summary and dashboard show the fraction of analyzed files that
received a valid model response. An empty JSON array is a valid review with
zero findings. Invalid responses trigger static checks for the affected file.

| Mode | Meaning |
| --- | --- |
| LLM | Every analyzed file received a valid model response. |
| MIXED | Some files used the model and others used static checks. |
| RULES | No file received a valid model response. The summary distinguishes disabled AI, fallback, and an empty review. |

Open a dashboard review for stage timings, per-file results, attempts and
sanitized fallback reasons. Older jobs retain their original labels with
unknown coverage. See [review operations and benchmarks](docs/REVIEW-RELIABILITY.md)
for provider limits, migration details and local measurements.

## Repo learning
Chunks of the repo are indexed into PostgreSQL (`repo_chunks`). The schema is
**pgvector-ready**: on servers with the extension (Neon does), add the vector
column per the note in `V1__init.sql` and enable `EMBEDDING_ENABLED=true`.
Until then retrieval uses a **file-sampling / keyword fallback** over the same
chunks, and findings cite retrieved pattern context. Both modes are labelled
honestly in code and docs — no claim of semantic search while sampling is active.

## Dashboard
React/TypeScript with **GitHub OAuth sign-in**, installations and repos,
review list with severity filters, finding detail, per-severity stats.

## Run locally in VS Code

You need Docker Desktop, Python 3, Node.js 20 and, to set breakpoints, Java 21 or newer. Open the folder in VS Code, then:

1. **Terminal > Run Task > 1. Set up (once)** writes `.env`, installs the packages and starts everything on [http://localhost:5174](http://localhost:5174/).
2. **Run and Debug > Start everything** runs the backend and the website from your code, with breakpoints, on the same address.
3. **Terminal > Run Task > 2. Check everything before a push** runs the same tests as CI, on a database of their own.

`python scripts/dev.py --help` lists the same commands for a terminal. A new local dashboard is empty: reviews arrive through GitHub webhooks, which need the GitHub App keys in `.env` and an address GitHub can reach. An empty `LLM_API_KEY` means RULES mode.

## Tests
Run `mvn test` in `backend` with Java 21. The tests include an HTTP provider
fixture, concurrency and fallback checks, plus scoped Spring/H2 dashboard tests.
CI repeats the recovery tests on PostgreSQL with the real Flyway migrations. To do
the same locally, set `PRAGENT_TEST_DATABASE_URL`, `PRAGENT_TEST_DATABASE_USERNAME`
and `PRAGENT_TEST_DATABASE_PASSWORD` to a throwaway database.
Run `npm ci && npm test && npm run build` in `frontend`.

## Honesty notes
- Findings are advisory; they do not replace human review, and review quality in LLM mode is model-dependent.
- Deployed and live (links above); the GitHub App is registered and installed on the owner's CloudPilot and DealFlow repositories.
