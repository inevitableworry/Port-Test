# Cloudflare deployment: fiber.orosapp.us

Staging branch only. No live DNS, Cloudflare account, Access application or D1 database was created. Obtain employer approval before processing real data. This Worker is a separate port of the existing Flask API; the Port-Test HTML is copied unchanged.

## Before deploying

1. Confirm orosapp.us is an active zone in your Cloudflare account and that fiber.orosapp.us is unused. Do not remove an existing DNS record without reviewing it.
2. In Zero Trust > Access > Applications, create a self-hosted application covering the entire fiber.orosapp.us hostname. Allow only approved individual/team identities; no public bypass. Copy its Application Audience (AUD) and team domain (https://YOURTEAM.cloudflareaccess.com).
3. In a local checkout of the cloudflare-deploy branch, enter the cloudflare directory and run npm install, npx wrangler login, then npx wrangler d1 create fiber-operations.
4. Edit wrangler.json: set the returned database_id, ACCESS_TEAM_DOMAIN, ACCESS_AUD and ADMIN_EMAILS (comma-separated approved supervisor addresses). These settings are configuration, not a substitute for the Access allow policy. Do not commit real secrets.
5. Run npx wrangler d1 migrations apply fiber-operations --remote. Run npm run build and npm run check. Deploy with npx wrangler deploy. Set the secret with npx wrangler secret put ADMIN_PASSWORD (at least 16 characters). The domain route is configured in wrangler.json; workers.dev and previews are disabled. No authentication configuration means the Worker denies all requests.
6. Verify Access denies unauthorized users, then test with approved identities and synthetic rack labels/test data. Port-Test is at https://fiber.orosapp.us/ and Fiber-Splicing at https://fiber.orosapp.us/splicing/. The existing Admin dialog also requires ADMIN_PASSWORD and an approved admin email.

## Operational cautions

- This is a candidate backend, not field-tested. Test D1 migrations, Worker API parity, multi-device writes, offline queue/reconnect, admin authorization, and data retention before production.
- Cloudflare Access JWTs are verified in the Worker for every request; access to the URL alone is not authorization. Splicer names remain self-reported. Existing app supervisor/peer functions are unchanged.
- Each rack is stored as compressed JSON (oversized records are rejected); per-fiber test results are separately indexed. D1 limits and polling volume may require Workers Paid and performance tuning. The database is initially empty; browser data at other origins does not migrate automatically. The Flask SQLite database requires an explicit migration.
- The build pins Fiber-Splicing to the currently committed revision. Update the pin after reviewing future changes. Girth-line mappings and original tray records are device-local as before. Back up data independently and establish authorized retention and access rules.
