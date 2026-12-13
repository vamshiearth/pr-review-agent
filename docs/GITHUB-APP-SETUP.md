# GitHub App registration — exact steps for Vamshi (do this once)

The code is complete; GitHub Apps can only be created by the account owner in
the GitHub UI, and the private key must never pass through chat.

## 1. Create the App
GitHub → Settings → Developer settings → GitHub Apps → **New GitHub App**

- **Name:** `vamshi-pr-review-agent` (must be globally unique — add a suffix if taken)
- **Homepage URL:** `https://vamshikasarla.netlify.app` (update after deploy)
- **Webhook URL:** `https://<backend-host>/webhooks/github` (fill in after the Render deploy; use a placeholder URL to save, then edit)
- **Webhook secret:** generate a long random string, save it — this becomes `GITHUB_WEBHOOK_SECRET`
- **Permissions (Repository):** Pull requests = Read & write · Contents = Read-only · Metadata = Read-only (auto) · Checks = Read & write (optional)
- **Subscribe to events:** ☑ Pull request · ☑ Installation target / app install events are delivered automatically
- **Where can this App be installed?** Only on this account (start private; public later if wanted)

## 2. Generate the private key
On the App page → **Private keys → Generate a private key**. A `.pem` file downloads.
Store it ONLY as the Render env var `GITHUB_APP_PRIVATE_KEY_PEM` (paste contents,
newlines are handled). Never commit it, never send it in chat.

## 3. Values to bring back to the deploy step
- App ID (number at the top of the App page) → `GITHUB_APP_ID`
- The webhook secret you chose → `GITHUB_WEBHOOK_SECRET`
- Confirmation the `.pem` was generated (not the key itself)

## 4. Install it
App page → **Install App** → choose DealFlow / CloudPilot (or a test repo) →
select repositories → Install. Opening a PR then triggers a review.

## 5. LLM key (for AI mode, optional but recommended)
Create a key with your chosen provider (OpenAI-compatible API shape) and set
`LLM_API_KEY` (+ `LLM_MODEL` / `LLM_BASE_URL` if not OpenAI) on Render.
Without it the product still works in honestly-labelled RULES mode.
