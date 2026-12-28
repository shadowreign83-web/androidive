import crypto from 'node:crypto';
import http, { IncomingMessage, ServerResponse } from 'node:http';

export type SupportedProviderId = 'openai-realtime' | 'gemini-live';

export interface BackendConfig {
  nodeEnv: 'production' | 'development' | 'test';
  port: number;
  clientTokens: string[];
  openAiApiKey: string;
  geminiApiKey: string;
  allowedOrigins: string[];
  allowInsecureLocalDev: boolean;
  defaultTokenTtlSeconds: number;
  rateLimitPerMinute: number;
  fetchImpl?: typeof fetch;
}

interface IssuedTokenRecord {
  tokenId: string;
  clientHash: string;
  providerId: SupportedProviderId;
  modelId: string;
  expiresAtEpochMs: number;
  revoked: boolean;
  issuedAtEpochMs: number;
}

const PROVIDER_META: Record<
  SupportedProviderId,
  { defaultModel: string; transport: string; supportsEphemeralMint: boolean }
> = {
  'openai-realtime': {
    defaultModel: 'gpt-realtime',
    transport: 'websocket',
    supportsEphemeralMint: true,
  },
  'gemini-live': {
    defaultModel: 'gemini-2.0-flash-exp',
    transport: 'websocket',
    supportsEphemeralMint: true,
  },
};

const MODEL_ID_REGEX = /^[a-zA-Z0-9._-]{3,64}$/;
const TOKEN_ID_REGEX = /^[a-zA-Z0-9_-]{8,64}$/;
const MAX_BODY_BYTES = 16 * 1024;

function sha256Hex(input: string): string {
  return crypto.createHash('sha256').update(input, 'utf8').digest('hex');
}

function timingSafeMatch(candidate: string, allowedList: string[]): string | null {
  const candidateDigest = crypto.createHash('sha256').update(candidate, 'utf8').digest();
  for (const allowed of allowedList) {
    if (!allowed) continue;
    const allowedDigest = crypto.createHash('sha256').update(allowed, 'utf8').digest();
    if (crypto.timingSafeEqual(candidateDigest, allowedDigest)) {
      return sha256Hex(allowed);
    }
  }
  return null;
}

function sendJson(
  res: ServerResponse,
  status: number,
  body: unknown,
  originHeader?: string,
  allowedOrigins: string[] = []
): void {
  res.statusCode = status;
  res.setHeader('Content-Type', 'application/json; charset=utf-8');
  res.setHeader('Cache-Control', 'no-store');
  res.setHeader('X-Content-Type-Options', 'nosniff');
  if (originHeader && allowedOrigins.includes(originHeader)) {
    res.setHeader('Access-Control-Allow-Origin', originHeader);
    res.setHeader('Vary', 'Origin');
  }
  res.end(JSON.stringify(body));
}

async function readJsonBody(req: IncomingMessage): Promise<Record<string, unknown> | null> {
  return new Promise((resolve, reject) => {
    let size = 0;
    const chunks: Buffer[] = [];
    req.on('data', (chunk: Buffer) => {
      size += chunk.length;
      if (size > MAX_BODY_BYTES) {
        req.destroy();
        reject(new Error('PAYLOAD_TOO_LARGE'));
        return;
      }
      chunks.push(chunk);
    });
    req.on('end', () => {
      if (chunks.length === 0) {
        resolve({});
        return;
      }
      try {
        const parsed = JSON.parse(Buffer.concat(chunks).toString('utf8'));
        if (parsed && typeof parsed === 'object' && !Array.isArray(parsed)) {
          resolve(parsed as Record<string, unknown>);
        } else {
          resolve(null);
        }
      } catch {
        resolve(null);
      }
    });
    req.on('error', reject);
  });
}

export function loadConfigFromEnv(env: NodeJS.ProcessEnv = process.env): BackendConfig {
  const rawEnv = env.NODE_ENV;
  const nodeEnv: BackendConfig['nodeEnv'] =
    rawEnv === 'production' || rawEnv === 'test' ? rawEnv : 'development';
  const clientTokens = (env.ANDROIDIVE_CLIENT_TOKENS ?? '')
    .split(',')
    .map((s) => s.trim())
    .filter(Boolean);
  const allowedOrigins = (env.ALLOWED_ORIGINS ?? '')
    .split(',')
    .map((s) => s.trim())
    .filter(Boolean);
  return {
    nodeEnv,
    port: Number(env.PORT ?? 8080),
    clientTokens,
    openAiApiKey: (env.OPENAI_API_KEY ?? '').trim(),
    geminiApiKey: (env.GEMINI_API_KEY ?? '').trim(),
    allowedOrigins,
    allowInsecureLocalDev: env.ALLOW_INSECURE_LOCAL_DEV === 'true',
    defaultTokenTtlSeconds: Math.max(30, Math.min(600, Number(env.DEFAULT_TOKEN_TTL_SECONDS ?? 60))),
    rateLimitPerMinute: Math.max(1, Math.min(300, Number(env.RATE_LIMIT_PER_MINUTE ?? 20))),
  };
}

export function createTokenServer(config: BackendConfig) {
  const fetchFn = config.fetchImpl ?? globalThis.fetch;
  const issuedTokens = new Map<string, IssuedTokenRecord>();
  const rateBuckets = new Map<string, number[]>();

  function isRateLimited(clientHash: string, nowMs: number): boolean {
    const windowStart = nowMs - 60_000;
    const recent = (rateBuckets.get(clientHash) ?? []).filter((ts) => ts >= windowStart);
    if (recent.length >= config.rateLimitPerMinute) {
      rateBuckets.set(clientHash, recent);
      return true;
    }
    recent.push(nowMs);
    rateBuckets.set(clientHash, recent);
    return false;
  }

  function isHttpsSatisfied(req: IncomingMessage): boolean {
    if (config.nodeEnv !== 'production' && config.allowInsecureLocalDev) return true;
    if (config.nodeEnv === 'test') return true;
    const proto = String(req.headers['x-forwarded-proto'] ?? '').split(',')[0].trim().toLowerCase();
    const socketEncrypted = Boolean((req.socket as { encrypted?: boolean }).encrypted);
    return proto === 'https' || socketEncrypted;
  }

  function authenticateClient(req: IncomingMessage): string | null {
    const header = req.headers.authorization;
    if (!header || !header.startsWith('Bearer ')) return null;
    const candidate = header.slice('Bearer '.length).trim();
    if (!candidate || config.clientTokens.length === 0) return null;
    return timingSafeMatch(candidate, config.clientTokens);
  }

  async function mintOpenAiEphemeralToken(
    modelId: string,
    clientHash: string,
    nowMs: number
  ): Promise<{ token: string; expiresAtEpochMs: number } | { error: string; status: number }> {
    if (!config.openAiApiKey) {
      return { status: 503, error: 'OPENAI_API_KEY is not configured on this token backend.' };
    }
    const resp = await fetchFn('https://api.openai.com/v1/realtime/client_secrets', {
      method: 'POST',
      headers: {
        Authorization: `Bearer ${config.openAiApiKey}`,
        'Content-Type': 'application/json',
        'OpenAI-Safety-Identifier': clientHash.slice(0, 32),
      },
      body: JSON.stringify({
        session: {
          type: 'realtime',
          model: modelId,
        },
      }),
    });
    if (!resp.ok) {
      return {
        status: 502,
        error: `Upstream OpenAI client_secrets request failed (HTTP ${resp.status}).`,
      };
    }
    const data = (await resp.json()) as {
      value?: string;
      expires_at?: number;
      client_secret?: { value?: string; expires_at?: number };
    };
    const token = data.value ?? data.client_secret?.value;
    const expiresSec = data.expires_at ?? data.client_secret?.expires_at;
    if (!token || typeof token !== 'string') {
      return { status: 502, error: 'Upstream OpenAI response did not include an ephemeral token.' };
    }
    const expiresAtEpochMs =
      typeof expiresSec === 'number' && expiresSec > 1_000_000_000
        ? expiresSec * 1000
        : nowMs + config.defaultTokenTtlSeconds * 1000;
    return { token, expiresAtEpochMs };
  }

  async function mintGeminiEphemeralToken(
    modelId: string,
    nowMs: number
  ): Promise<{ token: string; expiresAtEpochMs: number } | { error: string; status: number }> {
    if (!config.geminiApiKey) {
      return { status: 503, error: 'GEMINI_API_KEY is not configured on this token backend.' };
    }
    const expireTime = new Date(nowMs + config.defaultTokenTtlSeconds * 1000).toISOString();
    const url = `https://generativelanguage.googleapis.com/v1alpha/auth_tokens?key=${encodeURIComponent(config.geminiApiKey)}`;
    const resp = await fetchFn(url, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        uses: 1,
        expireTime,
        bidiGenerateContentSetup: {
          model: `models/${modelId}`,
        },
      }),
    });
    if (!resp.ok) {
      return {
        status: 502,
        error: `Upstream Gemini auth_tokens request failed (HTTP ${resp.status}).`,
      };
    }
    const data = (await resp.json()) as { name?: string; expireTime?: string };
    if (!data.name) {
      return { status: 502, error: 'Upstream Gemini response did not include an ephemeral token.' };
    }
    const parsedExp = data.expireTime ? Date.parse(data.expireTime) : NaN;
    const expiresAtEpochMs = Number.isFinite(parsedExp)
      ? parsedExp
      : nowMs + config.defaultTokenTtlSeconds * 1000;
    return { token: data.name, expiresAtEpochMs };
  }

  const server = http.createServer(async (req, res) => {
    const origin = typeof req.headers.origin === 'string' ? req.headers.origin : undefined;
    const method = req.method ?? 'GET';
    const parsedUrl = new URL(req.url ?? '/', 'http://localhost');
    const pathname = parsedUrl.pathname;

    if (method === 'OPTIONS') {
      if (origin && config.allowedOrigins.includes(origin)) {
        res.statusCode = 204;
        res.setHeader('Access-Control-Allow-Origin', origin);
        res.setHeader('Access-Control-Allow-Methods', 'GET, POST, DELETE, OPTIONS');
        res.setHeader('Access-Control-Allow-Headers', 'Authorization, Content-Type');
        res.setHeader('Vary', 'Origin');
        res.end();
        return;
      }
      res.statusCode = 403;
      res.end();
      return;
    }

    if (pathname === '/health' && method === 'GET') {
      sendJson(
        res,
        200,
        {
          status: 'ok',
          environment: config.nodeEnv,
          httpsRequired: !(config.nodeEnv !== 'production' && config.allowInsecureLocalDev),
          providersConfigured: {
            'openai-realtime': Boolean(config.openAiApiKey),
            'gemini-live': Boolean(config.geminiApiKey),
          },
        },
        origin,
        config.allowedOrigins
      );
      return;
    }

    if (!isHttpsSatisfied(req)) {
      sendJson(res, 426, { error: 'HTTPS is required for session-token endpoints.' }, origin, config.allowedOrigins);
      return;
    }

    if (pathname === '/v1/providers' && method === 'GET') {
      sendJson(
        res,
        200,
        {
          providers: Object.entries(PROVIDER_META).map(([id, meta]) => ({
            providerId: id,
            defaultModel: meta.defaultModel,
            transport: meta.transport,
            configured: id === 'openai-realtime' ? Boolean(config.openAiApiKey) : Boolean(config.geminiApiKey),
          })),
        },
        origin,
        config.allowedOrigins
      );
      return;
    }

    const clientHash = authenticateClient(req);
    if (!clientHash) {
      sendJson(res, 401, { error: 'Invalid or missing client authorization token.' }, origin, config.allowedOrigins);
      return;
    }

    if (pathname === '/v1/session-tokens' && method === 'POST') {
      const nowMs = Date.now();
      if (isRateLimited(clientHash, nowMs)) {
        sendJson(res, 429, { error: 'Rate limit exceeded. Retry shortly.' }, origin, config.allowedOrigins);
        return;
      }

      let body: Record<string, unknown> | null;
      try {
        body = await readJsonBody(req);
      } catch {
        sendJson(res, 413, { error: 'Request payload too large.' }, origin, config.allowedOrigins);
        return;
      }
      if (!body) {
        sendJson(res, 400, { error: 'Invalid JSON request body.' }, origin, config.allowedOrigins);
        return;
      }

      const rawProvider = body.providerId;
      if (rawProvider !== 'openai-realtime' && rawProvider !== 'gemini-live') {
        sendJson(res, 400, { error: 'Unsupported providerId.' }, origin, config.allowedOrigins);
        return;
      }
      const meta = PROVIDER_META[rawProvider];
      const rawModel = typeof body.modelId === 'string' && body.modelId.trim() ? body.modelId.trim() : meta.defaultModel;
      if (!MODEL_ID_REGEX.test(rawModel)) {
        sendJson(res, 400, { error: 'Invalid modelId format.' }, origin, config.allowedOrigins);
        return;
      }

      const minted =
        rawProvider === 'openai-realtime'
          ? await mintOpenAiEphemeralToken(rawModel, clientHash, nowMs)
          : await mintGeminiEphemeralToken(rawModel, nowMs);

      if ('error' in minted) {
        sendJson(res, minted.status, { error: minted.error }, origin, config.allowedOrigins);
        return;
      }

      const tokenId = `tok_${crypto.randomBytes(12).toString('base64url')}`;
      issuedTokens.set(tokenId, {
        tokenId,
        clientHash,
        providerId: rawProvider,
        modelId: rawModel,
        expiresAtEpochMs: minted.expiresAtEpochMs,
        revoked: false,
        issuedAtEpochMs: nowMs,
      });

      sendJson(
        res,
        201,
        {
          token: minted.token,
          tokenId,
          providerId: rawProvider,
          modelId: rawModel,
          expiresAtEpochMs: minted.expiresAtEpochMs,
          transport: meta.transport,
        },
        origin,
        config.allowedOrigins
      );
      return;
    }

    const statusMatch = pathname.match(/^\/v1\/session-tokens\/([^/]+)\/status$/);
    if (statusMatch && method === 'GET') {
      const tokenId = statusMatch[1];
      if (!TOKEN_ID_REGEX.test(tokenId)) {
        sendJson(res, 400, { error: 'Invalid tokenId.' }, origin, config.allowedOrigins);
        return;
      }
      const record = issuedTokens.get(tokenId);
      if (!record || record.clientHash !== clientHash) {
        sendJson(res, 404, { error: 'Token record not found.' }, origin, config.allowedOrigins);
        return;
      }
      const expired = Date.now() >= record.expiresAtEpochMs;
      sendJson(
        res,
        200,
        {
          tokenId: record.tokenId,
          providerId: record.providerId,
          modelId: record.modelId,
          revoked: record.revoked,
          expired,
          expiresAtEpochMs: record.expiresAtEpochMs,
        },
        origin,
        config.allowedOrigins
      );
      return;
    }

    const deleteMatch = pathname.match(/^\/v1\/session-tokens\/([^/]+)$/);
    if (deleteMatch && method === 'DELETE') {
      const tokenId = deleteMatch[1];
      if (!TOKEN_ID_REGEX.test(tokenId)) {
        sendJson(res, 400, { error: 'Invalid tokenId.' }, origin, config.allowedOrigins);
        return;
      }
      const record = issuedTokens.get(tokenId);
      if (!record || record.clientHash !== clientHash) {
        sendJson(res, 404, { error: 'Token record not found.' }, origin, config.allowedOrigins);
        return;
      }
      record.revoked = true;
      sendJson(res, 200, { tokenId, revoked: true }, origin, config.allowedOrigins);
      return;
    }

    sendJson(res, 404, { error: 'Route not found.' }, origin, config.allowedOrigins);
  });

  return server;
}

// Start server when executed directly via `tsx src/server.ts`
const isDirectExecution =
  typeof process !== 'undefined' &&
  process.argv[1] &&
  import.meta.url.endsWith(process.argv[1].replace(/\\/g, '/'));

if (isDirectExecution) {
  const cfg = loadConfigFromEnv(process.env);
  const server = createTokenServer(cfg);
  server.listen(cfg.port, () => {
    console.log(
      `[androidive-token-backend] listening on port ${cfg.port} (env=${cfg.nodeEnv}, openaiConfigured=${Boolean(cfg.openAiApiKey)}, geminiConfigured=${Boolean(cfg.geminiApiKey)})`
    );
  });
}
