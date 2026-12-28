# Androidive Session Token Backend

Independent, zero-dependency HTTPS service that keeps permanent AI provider credentials (`OPENAI_API_KEY`, `GEMINI_API_KEY`) strictly on the server and issues short-lived client session tokens to authenticated Androidive clients.

## API Contract

- `GET /health` — Service status and provider credential availability booleans (never exposes keys).
- `GET /v1/providers` — Supported provider IDs, default models, transport types, and configuration state.
- `POST /v1/session-tokens` — Requires `Authorization: Bearer <client-token>`. Body: `{ "providerId": "openai-realtime" | "gemini-live", "modelId"?: "..." }`. Returns `201 { token, tokenId, providerId, modelId, expiresAtEpochMs, transport }`.
- `GET /v1/session-tokens/:tokenId/status` — Requires client auth & matching owner. Returns `{ tokenId, providerId, modelId, revoked, expired, expiresAtEpochMs }`.
- `DELETE /v1/session-tokens/:tokenId` — Requires client auth & matching owner. Marks token revoked.

## Development vs Production Configuration

Copy `.env.example` to `.env` (never commit `.env`):
- **Development**: `NODE_ENV=development`, `ALLOW_INSECURE_LOCAL_DEV=true` (permits local emulator/localhost testing).
- **Production**: `NODE_ENV=production`, `ALLOW_INSECURE_LOCAL_DEV=false` (strict HTTPS enforcement via TLS terminator `X-Forwarded-Proto: https`). Replace static `ANDROIDIVE_CLIENT_TOKENS` with OIDC / Firebase ID token verification before multi-user launch, and back the revocation map & rate limiter with Redis or a database for multi-instance deployments.

## Run & Test

```bash
cd androidive-backend
npm test
npm start
```
