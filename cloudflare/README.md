# PR Review Agent on Cloudflare and Supabase

A second deployment, separate from the one on Netlify and Render. It lives on the `cloudflare` branch,
and comes in two versions that share everything except where the Java backend runs.

## Free version

```text
Browser -> Worker (free) -> website files
                         -> Render (free): the Java backend -> Supabase (free)
```

Every push to `main` updates both halves by itself: Cloudflare builds the website, and Render builds the backend
`pr-review-agent-api`, which has the GitHub App and the reviews. (`BACKEND_URL` in `wrangler.free.jsonc` says which one.)

The [CloudPilot](https://github.com/vamshiearth/CloudPilot/tree/cloudflare/cloudflare) repository can also set up a second,
empty backend with `render.yaml`, from the `cloudflare` branch and with its data in Supabase.

Good to know:

- A free backend stops after 15 quiet minutes. The Worker holds the next request until it is up again.
- All free services in a Render workspace share 750 hours a month. If they run out, all of them stop until next month.
- Supabase pauses a free project after a week without activity. It can be turned on again in the dashboard.

To review pull requests, the free version needs its own GitHub App too, as described under "The GitHub App" below.
Put the values in Render instead, under the names `GITHUB_APP_ID`, `GITHUB_APP_PRIVATE_KEY_PEM`, `GITHUB_WEBHOOK_SECRET`,
`GITHUB_OAUTH_CLIENT_ID` and `GITHUB_OAUTH_CLIENT_SECRET`, with the site address as `OAUTH_API_BASE` and `FRONTEND_URL`.
The webhook secret is also needed in the CloudPilot repository, as `APP_WEBHOOK_SECRET`, because the Worker checks it.

## Paid version

The backend runs on Cloudflare too, in a container. It wakes faster, and needs the Workers Paid plan.

```text
Browser -> Worker -> website files (frontend/dist)
                 -> container: the Java backend -> Supabase, schema "pragent"
```

The container starts on the first request and stops after a quiet period, so the first visit
after a break has to wait for it. There is never more than one instance.

### Deploying

Every push to `cloudflare` runs `.github/workflows/cloudflare.yml`. It builds everything, tries the
container against a database set up like Supabase, and then deploys. It needs these repository secrets
(Settings → Secrets and variables → Actions):

| Secret | Where it comes from |
| --- | --- |
| `CLOUDFLARE_API_TOKEN` | Cloudflare → API tokens. Use the "Edit Cloudflare Workers" template and add **Containers: Edit** |
| `CLOUDFLARE_ACCOUNT_ID` | Cloudflare → Workers, on the right |
| `SUPABASE_DB_URL` | Supabase → Connect → **Session pooler**, with the password filled in |
| `APP_*`, `LLM_*` | Optional, see below |

Containers need the Workers Paid plan. The app's database password is made on the
first deploy and stored only as Worker secrets.

The three apps share one Supabase project. Each has its own schema and its own login, which cannot read the others.

### The GitHub App

A GitHub App sends its events to one address, so this deployment needs its own App. Leave the existing one alone.
Without these secrets the site still runs, but it reviews nothing and nobody can sign in.

1. GitHub → Settings → Developer settings → GitHub Apps → **New GitHub App**.
   Permissions, all under Repository: Pull requests read and write, Contents read-only.
   Subscribe to: Pull request.
2. Fill in the addresses, with the site address that the deploy printed:
   - Callback URL: `https://<site>/auth/callback`
   - Webhook URL: `https://<site>/webhooks/github`, content type JSON
   - Webhook secret: a long random text
3. Generate a private key and a client secret.
4. Add the repository secrets `APP_ID`, `APP_CLIENT_ID`, `APP_CLIENT_SECRET`, `APP_WEBHOOK_SECRET` and
   `APP_PRIVATE_KEY_PEM` (the whole file). For AI reviews add `LLM_API_KEY`, and `LLM_BASE_URL` and `LLM_MODEL`
   if the provider is not OpenAI.
5. Run the workflow again, then install the App on a repository.

If the App is installed on a repository that also has the old one, each pull request gets two reviews.

The Worker checks the signature of each webhook, stores it and answers at once. The container then gets it when
it is awake, because GitHub gives up after 10 seconds and does not send an event again.

### Good to know

- Wrangler prints a notice that this way of scheduling containers is being replaced. It still works.
  Moving later is safe, because all data is in Supabase.
