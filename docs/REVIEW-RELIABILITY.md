# How it stays reliable

## Who reads

Claude is asked first when `ANTHROPIC_API_KEY` is set. The provider in `LLM_*` is the backup, or the only one without a
Claude key. When nobody can answer, the fixed checks in `RulesEngine` read the files.

| Variable | Default | Meaning |
| --- | ---: | --- |
| `CLAUDE_MODEL` | claude-sonnet-5-6 | Any Claude model with structured outputs |
| `LLM_FILES_PER_REQUEST` | 10 | Files that are read in one request, up to 30,000 characters |
| `LLM_MAX_CONCURRENCY` | 2 | Requests at the same time, 1 to 8 |
| `LLM_REQUESTS_PER_MINUTE` | 10 | Evenly spaced, retries included |
| `LLM_MAX_RETRIES` | 2 | After the first attempt, 0 to 5 |
| `LLM_INITIAL_BACKOFF_MS`, `LLM_MAX_BACKOFF_MS` | 1000, 30000 | The wait between attempts, unless `Retry-After` asks for more |

Each AI has a budget of its own, for all reviews of one server together.

- **Too busy** (408, 429, 5xx, no connection): tried again after a growing wait.
- **Used up** (a daily quota, a spending limit, an empty account, a wrong key, or three refusals in a row): left alone
  for 15 minutes. The website says so.
- **An answer nobody can read**, that was cut off or refused: never counts as a clean file. A group of files is split in
  two and asked again, and a single file goes to the next reader.
- **Six minutes** is the most one review spends on the AI. The files that are left go to the fixed checks.

## What a review records

Every review has a `trace`: for each file who read it, how many attempts it took and why the AI did not answer, plus how
long each step took. It holds no code, prompt, key or error text. In the logs, look for `provider_failure`,
`provider_fallback` and `review_finished`.

## Interruptions

The row in `review_jobs` is what counts, not the queue in memory. A server that works on a job refreshes `updated_at`
every 30 seconds. An unfinished job that was quiet for three minutes is taken over with a conditional update, so two
servers can't both have it.

Before a job that was taken over posts anything, it looks for a review with its own hidden marker on the pull request.
A review that went out just before the interruption is not repeated. Jobs older than six hours, and those that were
interrupted three times, are closed with a reason. A job for older commits is replaced by the newer one.

`PRAGENT_RECOVERY_INTERVAL_MS` changes how often it looks. The log lines are `review_deferred`, `review_recovered` and
`review_abandoned`.

## Large pull requests

GitHub refuses the diff of a very large pull request, so the server then reads the list of files instead. A review reads
50 files at most and says how many it left out. It writes 25 comments at most, blockers first, because GitHub times out
on many more. The rest is listed in the summary. If GitHub takes no comments at all, everything goes into the summary.

## Measured on December 15, 2026

Milliseconds from the message to the finished review, median of five, on one computer with a simulated GitHub and a
simulated AI that answers in 100 ms. This was one request per file, before files were read in groups.

| Requests at the same time | 1 file | 5 files | 18 files |
| --- | ---: | ---: | ---: |
| One after another | 147 | 614 | 2010 |
| 8 | 143 | 150 | 361 |

The script is in the history: `git show da82604:scripts/benchmark.py`.
