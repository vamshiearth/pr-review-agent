# PR Review Agent

A GitHub App that reads every pull request, comments on the exact lines that will cause trouble,
and says how risky the change is. It gives advice. It never approves, blocks or merges.

**Website:** https://pr-review-agent.vamshiboston.workers.dev ·
**A real review:** [CloudPilot #4](https://github.com/vamshiearth/CloudPilot/pull/4) ·
**Add it:** [GitHub App](https://github.com/apps/vamshi-pr-review-agent/installations/new)

The free server sleeps when nobody uses it, so the first page can take about a minute.

## What happens to a pull request

1. GitHub sends a signed message when a pull request is opened or gets new commits. The server checks the
   signature, saves the job and answers right away. A delivery that comes twice counts once.
2. The changes are split by file. Lock files, generated files, pictures and what the team ignores are left out.
3. Claude reads up to ten files per request and answers in a fixed format. If Claude can't answer, Gemini is asked.
   If nobody can, fixed checks read the files. **Every review says who read what**, and no file goes unread.
4. The findings become comments on their lines, with a one-line fix where there is one, and a risk from 0 to 100:
   25 for a blocker, 10 for a warning, 3 for a nit.
5. A new push is read again. What was fixed is ticked off, and what was said before is not said twice.
   A push that comes during a review replaces it.

A review that a restart interrupts goes on by itself. [How it stays reliable](docs/REVIEW-RELIABILITY.md) has the details.

## House rules

A file named `.pr-agent.yaml` in the top folder of a repository decides what counts. The
[rules page](https://pr-review-agent.vamshiboston.workers.dev/#/rules) writes it for you.

```yaml
min_severity: WARNING          # BLOCKER, WARNING or NIT
disabled_checks: [STYLE]
severity_overrides:
  MISSING_TEST: WARNING
ignored_paths:
  - "db/migration/**"
guidelines:                    # for the AI, in your own words
  - Money is always BigDecimal
learn_from_repo: true          # keeps short pieces of your code, to compare new code with
```

A line that can't be used is named in the review and on the website.

## How it is built

- **`backend/`** Java 21, Spring Boot, PostgreSQL with Flyway. Start reading at `WebhookController`, then `ReviewService`.
- **`frontend/`** React, TypeScript, three.js. `src/site` is the website, `src/app` the screens behind it, and
  `src/review` what both share. The fixed checks exist twice, in `RulesEngine.java` and in `src/review/checks.ts`, so
  the website can review code while you type. Both have to pass the same cases in `checks.json`.
- **Privacy:** a private repository is only visible to signed-in people who can open it on GitHub. Logs never hold
  code, prompts or keys. The server keeps the remarks, not the files.

## Run it in VS Code

You need Docker Desktop, Python 3 and Node.js 22. For breakpoints in the backend, also Java 21. Open the folder, then:

1. **Terminal > Run Task > 1. Set up (once)** writes `.env`, installs the packages and starts everything on http://localhost:5174.
2. **Run and Debug > Start everything** runs both parts from your code, with breakpoints, on the same address.
3. **Terminal > Run Task > 2. Check everything before a push** runs the tests that GitHub runs, on a database of their own.

A new installation is empty and shows examples. Reviews need the keys of a GitHub App in `.env` and an address that
GitHub can reach: [setting up the app](docs/GITHUB-APP-SETUP.md).

By [Vamshi Kasarla](https://vamshiclaude-portfolio.vamshiboston.workers.dev)
