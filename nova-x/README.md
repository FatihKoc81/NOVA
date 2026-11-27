# NOVA X

NOVA X is a Turkish-language PWA dashboard with a Cloudflare Worker that researches public news RSS feeds, drafts a concise source-linked post with OpenAI, and can publish it to X automatically.

## Deployment

1. In Cloudflare Dashboard → Workers & Pages → KV, create a namespace named `NOVA_X_CONFIG`.
2. Copy its namespace ID into `wrangler.toml`, replacing `REPLACE_WITH_CLOUDFLARE_KV_NAMESPACE_ID`.
3. In GitHub repository Settings → Secrets and variables → Actions, add `CLOUDFLARE_API_TOKEN` (Worker Scripts: Edit permission) and `CLOUDFLARE_ACCOUNT_ID`.
4. Add Worker secrets in Cloudflare Dashboard → Workers & Pages → nova-x → Settings → Variables and Secrets: `ADMIN_PASSWORD`, `OPENAI_API_KEY`, `X_API_KEY`, `X_API_SECRET`, `X_ACCESS_TOKEN`, `X_ACCESS_TOKEN_SECRET`.
5. Ensure the X developer app has permission to write posts and the user access tokens belong to the account that should publish.
6. Pushes to the `nova-x` branch deploy automatically through GitHub Actions. The first deployment can also be started from Actions → Deploy NOVA X → Run workflow.
7. Open the Worker URL, sign in with `ADMIN_PASSWORD`, choose topics and daily limit, save settings, then enable automatic posting.

The scheduled trigger runs every three hours. The first deployment starts with automatic posting disabled. Manual posting is available from the dashboard.

## Security

- Never put API keys in frontend files or commit them to Git.
- Keep all API credentials in Cloudflare Worker Secrets.
- Protect the dashboard with a long, unique `ADMIN_PASSWORD`.
- X API access may require a paid X developer plan. No paid X tier or other paid service should be enabled without the account owner's approval.
- Research uses Google News RSS feeds. Headlines are treated as leads, not verified facts; the generated post includes a source link.
- The worker caps automatic posts at the configured daily limit (1–12, default 4).

## Current limits

This MVP creates one source-linked post per run. It does not reply to users, follow accounts, send DMs, or engage in coordinated activity. Scheduled research is limited by Cloudflare Cron reliability and provider availability. Review the post history and X account after deployment.
