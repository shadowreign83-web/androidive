import assert from 'node:assert/strict';
import test from 'node:test';
import { AddressInfo } from 'node:net';
import { BackendConfig, createTokenServer } from './server';

async function withServer(
  overrides: Partial<BackendConfig>,
  fn: (baseUrl: string) => Promise<void>
) {
  const server = createTokenServer({
    nodeEnv: 'test',
    port: 0,
    clientTokens: ['client-alpha', 'client-beta'],
    openAiApiKey: 'test-upstream-openai-placeholder',
    geminiApiKey: '',
    allowedOrigins: [],
    allowInsecureLocalDev: false,
    defaultTokenTtlSeconds: 60,
    rateLimitPerMinute: 20,
    ...overrides,
  });
  await new Promise<void>((resolve) => server.listen(0, '127.0.0.1', resolve));
  const { port } = server.address() as AddressInfo;
  try {
    await fn(`http://127.0.0.1:${port}`);
  } finally {
    await new Promise<void>((resolve, reject) =>
      server.close((err) => (err ? reject(err) : resolve()))
    );
  }
}

test('health reports configuration booleans without leaking secrets', async () => {
  await withServer({}, async (baseUrl) => {
    const res = await fetch(`${baseUrl}/health`);
    assert.equal(res.status, 200);
    const text = await res.text();
    assert.equal(text.includes('test-upstream-openai-placeholder'), false);
    const body = JSON.parse(text);
    assert.equal(body.providersConfigured['openai-realtime'], true);
    assert.equal(body.providersConfigured['gemini-live'], false);
  });
});

test('production mode enforces HTTPS before minting tokens', async () => {
  await withServer({ nodeEnv: 'production', allowInsecureLocalDev: false }, async (baseUrl) => {
    const res = await fetch(`${baseUrl}/v1/session-tokens`, {
      method: 'POST',
      headers: {
        Authorization: 'Bearer client-alpha',
        'Content-Type': 'application/json',
      },
      body: JSON.stringify({ providerId: 'openai-realtime' }),
    });
    assert.equal(res.status, 426);
  });
});

test('rejects unauthenticated requests and invalid provider/model inputs', async () => {
  await withServer({}, async (baseUrl) => {
    const noAuth = await fetch(`${baseUrl}/v1/session-tokens`, { method: 'POST' });
    assert.equal(noAuth.status, 401);

    const badProvider = await fetch(`${baseUrl}/v1/session-tokens`, {
      method: 'POST',
      headers: { Authorization: 'Bearer client-alpha', 'Content-Type': 'application/json' },
      body: JSON.stringify({ providerId: 'unknown-provider' }),
    });
    assert.equal(badProvider.status, 400);

    const badModel = await fetch(`${baseUrl}/v1/session-tokens`, {
      method: 'POST',
      headers: { Authorization: 'Bearer client-alpha', 'Content-Type': 'application/json' },
      body: JSON.stringify({ providerId: 'openai-realtime', modelId: '../bad' }),
    });
    assert.equal(badModel.status, 400);
  });
});

test('mints ephemeral OpenAI token, checks ownership, and revokes cleanly', async () => {
  const futureSec = Math.floor(Date.now() / 1000) + 120;
  let capturedUrl = '';
  let capturedAuth = '';
  let capturedBetaHeader: string | null = null;

  const stubFetch: typeof fetch = async (input, init) => {
    capturedUrl = String(input);
    const headers = new Headers(init?.headers);
    capturedAuth = headers.get('Authorization') ?? '';
    capturedBetaHeader = headers.get('OpenAI-Beta');
    return new Response(
      JSON.stringify({ value: 'ek_test_ephemeral_token', expires_at: futureSec }),
      { status: 200, headers: { 'Content-Type': 'application/json' } }
    );
  };

  await withServer({ fetchImpl: stubFetch }, async (baseUrl) => {
    const mintRes = await fetch(`${baseUrl}/v1/session-tokens`, {
      method: 'POST',
      headers: { Authorization: 'Bearer client-alpha', 'Content-Type': 'application/json' },
      body: JSON.stringify({ providerId: 'openai-realtime', modelId: 'gpt-realtime' }),
    });
    assert.equal(mintRes.status, 201);
    assert.equal(capturedUrl, 'https://api.openai.com/v1/realtime/client_secrets');
    assert.equal(capturedAuth, 'Bearer test-upstream-openai-placeholder');
    assert.equal(capturedBetaHeader, null);

    const minted = (await mintRes.json()) as {
      token: string;
      tokenId: string;
      expiresAtEpochMs: number;
      transport: string;
    };
    assert.equal(minted.token, 'ek_test_ephemeral_token');
    assert.equal(minted.transport, 'websocket');
    assert.equal(minted.expiresAtEpochMs, futureSec * 1000);

    // Other client cannot read or revoke client-alpha's token.
    const wrongOwner = await fetch(`${baseUrl}/v1/session-tokens/${minted.tokenId}`, {
      method: 'DELETE',
      headers: { Authorization: 'Bearer client-beta' },
    });
    assert.equal(wrongOwner.status, 404);

    // Owner revokes successfully.
    const revokeRes = await fetch(`${baseUrl}/v1/session-tokens/${minted.tokenId}`, {
      method: 'DELETE',
      headers: { Authorization: 'Bearer client-alpha' },
    });
    assert.equal(revokeRes.status, 200);

    const statusRes = await fetch(`${baseUrl}/v1/session-tokens/${minted.tokenId}/status`, {
      headers: { Authorization: 'Bearer client-alpha' },
    });
    assert.equal(statusRes.status, 200);
    const status = (await statusRes.json()) as { revoked: boolean };
    assert.equal(status.revoked, true);
  });
});

test('missing provider credential returns 503 instead of fabricating a token', async () => {
  await withServer({ geminiApiKey: '' }, async (baseUrl) => {
    const res = await fetch(`${baseUrl}/v1/session-tokens`, {
      method: 'POST',
      headers: { Authorization: 'Bearer client-alpha', 'Content-Type': 'application/json' },
      body: JSON.stringify({ providerId: 'gemini-live' }),
    });
    assert.equal(res.status, 503);
  });
});

test('enforces per-client rate limits cleanly', async () => {
  const stubFetch: typeof fetch = async () =>
    new Response(
      JSON.stringify({ value: 'ek_rl_token', expires_at: Math.floor(Date.now() / 1000) + 60 }),
      { status: 200 }
    );

  await withServer({ rateLimitPerMinute: 1, fetchImpl: stubFetch }, async (baseUrl) => {
    const first = await fetch(`${baseUrl}/v1/session-tokens`, {
      method: 'POST',
      headers: { Authorization: 'Bearer client-alpha', 'Content-Type': 'application/json' },
      body: JSON.stringify({ providerId: 'openai-realtime' }),
    });
    assert.equal(first.status, 201);

    const second = await fetch(`${baseUrl}/v1/session-tokens`, {
      method: 'POST',
      headers: { Authorization: 'Bearer client-alpha', 'Content-Type': 'application/json' },
      body: JSON.stringify({ providerId: 'openai-realtime' }),
    });
    assert.equal(second.status, 429);
  });
});
