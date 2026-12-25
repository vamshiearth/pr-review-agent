# Review operations and benchmarks

## Deployment

Deploy the backend first. Flyway V3 adds a nullable JSONB column to
`review_jobs` and an index on `repo_chunks.repository_id`. No historical
records are rewritten. Old jobs can have an LLM label even when only some
files used the model. Keep their coverage unknown. Deploy the dashboard
against the upgraded API. Before reverting to a build that cannot read
`MIXED`, account for jobs that already carry that value.

Set these environment variables on the backend. Defaults are conservative
starting values. Check the actual model and project quotas before tuning.

| Variable | Default | Meaning |
| --- | ---: | --- |
| `LLM_MAX_CONCURRENCY` | 2 | Simultaneous model attempts across all jobs, 1–8 |
| `LLM_REQUESTS_PER_MINUTE` | 10 | Evenly spaced request starts, including retries, 1–60000 |
| `LLM_MAX_RETRIES` | 2 | Retries after the initial attempt, 0–5 |
| `LLM_INITIAL_BACKOFF_MS` | 1000 | Initial backoff ceiling before jitter |
| `LLM_MAX_BACKOFF_MS` | 30000 | Upper bound on retry delay, up to 60000 ms |

Each application instance has its own budget. Divide a shared project's
allowance among replicas and other clients. The limiter controls requests.
Token and daily allowances can still be exhausted. With the default pacing,
18 attempts require at least 102 seconds between the first and last starts.

A 408, 429, 5xx or transport error can trigger bounded exponential backoff with
jitter. A valid Retry-After header takes precedence over a shorter local delay.
A long 429 or 503 cooldown suspends further calls while static checks continue.
Check the configured key, permissions, endpoint and model for nonretryable
4xx responses. For 429s, compare usage with the project's request, token and
daily limits before increasing concurrency. A missing key bypasses the model.

## Diagnostics

Both scoped review endpoints return `coverage` and `trace`. Each file records
its engine, attempt count, total worker time, accumulated provider time and
terminal fallback reason. A valid empty array counts as a completed model
response. Coverage includes only analyzed files after exclusions and the cap.
A zero denominator produces null coverage percentage. `eligibleFiles` counts
eligible files before the cap. Files that return no findings still appear.

Look for `provider_failure` and `provider_fallback` in backend logs. Join by
job ID and one-based file index. Each failed call logs a status if available,
exception type and elapsed time. The log excludes response bodies, keys,
prompts and source. A recovered call has an increased attempt count.
For an invalid response, inspect the adapter's expected chat-completions
format with synthetic input. The supported answer is a JSON array of findings
or an empty array, optionally enclosed in a JSON code fence.

The `timingsMs` map reports queue delay, config fetch and parse, diff fetch
and filtering, index check, concurrent analysis, scoring and persistence,
and review posting. Total processing time starts when the worker loads the
job and ends before saving the final trace. Queue time is separate. File
durations overlap. Provider time excludes local pacing and backoff. These
measurements cannot capture GitHub webhook delivery or a sleeping host's wake
time. Use GitHub timestamps separately for a hosted end-to-end measurement.

## Interrupted reviews

Jobs wait in memory for a review thread, but the row in `review_jobs` is the
source of truth. While an instance holds a job it refreshes `updated_at` every
30 seconds. An unfinished job that has been quiet for three minutes is taken
over with a conditional update, so two instances cannot both claim it.

A resumed job replaces the findings saved by the earlier attempt. Before
posting, it looks on the pull request for a review carrying its own hidden
marker, so a review that went out just before the interruption is not repeated.

Some jobs are closed as FAILED with a reason instead of being resumed: those
older than six hours, those replaced by a newer commit, and those interrupted
three times. On the first start after upgrading, reviews left unfinished by
earlier versions are closed this way too. Nothing is posted for them.

Look for `review_deferred`, `review_recovered` and `review_abandoned` in the
logs. `PRAGENT_RECOVERY_INTERVAL_MS` changes how often the check runs.

## Repeatable local benchmark

Requirements are Java 21, Maven, Python 3.10+, OpenSSL and local PostgreSQL
tools (`initdb` and `pg_ctl` on PATH). Run as an ordinary user. The script
starts a temporary password-protected PostgreSQL cluster, the packaged service,
a loopback GitHub server and a local model stub. It sends signed synthetic
webhooks, verifies the posted review and reads the job back through the API.
No GitHub login or model key is needed. Output is JSON Lines on stdout.

```bash
(cd backend && mvn clean package)
python3 scripts/benchmark.py --runs 5 --workers 2 --check-fallback > /tmp/reviews-2.jsonl
python3 scripts/benchmark.py --runs 5 --workers 8 --check-fallback > /tmp/reviews-8.jsonl
```

The local stub sleeps 100 ms per request. The local run uses a high request
budget to isolate concurrency. One warm-up precedes the measured trials.
The optional fault check exercises a 429 followed by success, malformed JSON
and a 403. It requires a single mixed review with one of three files covered
by the model. Use `--jar` to replay the same fixtures against an earlier
packaged service. Omit `--check-fallback` for builds without file tracking.

### Local results on December 15, 2026

Median milliseconds from local webhook submission to arrival at the simulated
GitHub review endpoint. Five trials per size and configuration. All 60 trials
produced one ordered review with the expected synthetic finding on every file.
The diff hashes match across configurations. The local provider returned the
same finding every time. These numbers describe the local workload only.

| Build and model concurrency | 1 file | 5 files | 18 files |
| --- | ---: | ---: | ---: |
| 87a7459, sequential | 146.7 | 614.3 | 2009.5 |
| 45514f0, 8 concurrent | 137.8 | 145.6 | 362.4 |
| Reliability changes, 2 concurrent | 149.8 | 363.3 | 1000.0 |
| Reliability changes, 8 concurrent | 143.0 | 149.8 | 360.9 |

One 18-file trial at eight concurrent calls recovered after one retry.
The two eight-worker results are close. Lower concurrency trades elapsed
time for fewer simultaneous requests. The original hosted PRs used different
review modes, so an AI speedup on the hosted service remains unmeasured.

## Optional real provider run

Only `--live` sends synthetic prompts outside the machine and consumes model
quota. GitHub remains simulated. Set `LLM_API_KEY`, `LLM_BASE_URL`, `LLM_MODEL`
and `LLM_REQUESTS_PER_MINUTE` in the environment. Use a trusted HTTPS
chat-completions provider. Keep credentials out of files and shell history.
Start with `python3 scripts/benchmark.py --live --workers 1`. This runs one
file once and stops on incomplete coverage. Review the returned status and
fallback reasons. For repeated trials, explicitly set `--files` and `--runs`.
Compare identical diff hashes, full coverage and the same model, request
budget and warm state. Keep partial runs and retry counts in the report.
