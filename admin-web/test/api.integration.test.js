'use strict';

const test = require('node:test');
const assert = require('node:assert/strict');
const http = require('node:http');
const { createApp } = require('../src/app');
const { InMemoryRateLimitStore } = require('../src/rate-limiter');
const { createLogger } = require('../src/security-middleware');

function createMockDb(initialDevices = {}, options = {}) {
  const docs = new Map(Object.entries(initialDevices).map(([k, v]) => [k, { ...v }]));
  return {
    docs,
    collection(name) {
      return {
        limit() {
          return {
            async get() {
              if (options.failReadyz) throw new Error('Firestore unreachable');
              if (options.delayReadyzMs) {
                await new Promise((r) => setTimeout(r, options.delayReadyzMs));
              }
              return { empty: docs.size === 0, docs: [] };
            },
          };
        },
        doc(id) {
          return {
            async get() {
              if (options.throwOnGet) throw new Error('DB read explosion with /internal/path');
              return {
                exists: docs.has(id),
                data: () => (docs.has(id) ? { ...docs.get(id) } : undefined),
              };
            },
            async set(data) {
              docs.set(id, { ...data });
            },
            async update(patch) {
              const prev = docs.get(id) || {};
              docs.set(id, { ...prev, ...patch });
            },
          };
        },
      };
    },
  };
}

async function startServer(app) {
  return new Promise((resolve) => {
    const server = http.createServer(app);
    server.listen(0, '127.0.0.1', () => {
      const addr = server.address();
      resolve({
        baseUrl: `http://127.0.0.1:${addr.port}`,
        close: () => new Promise((r) => server.close(r)),
      });
    });
  });
}

test('Health checks (/healthz, /readyz) and HTTP security headers (SECURITY-04, RESILIENCY-06)', async () => {
  const logs = [];
  const app = createApp({
    db: createMockDb(),
    auth: { verifyIdToken: async () => ({ uid: 'u1' }) },
    rateLimiter: new InMemoryRateLimitStore(),
    firebaseConfig: { projectId: 'test-proj' },
    logger: createLogger((line) => logs.push(JSON.parse(line))),
  });
  const srv = await startServer(app);
  try {
    const h = await fetch(`${srv.baseUrl}/healthz`);
    assert.equal(h.status, 200);
    assert.deepEqual(await h.json(), { ok: true, status: 'alive' });
    assert.equal(h.headers.get('x-powered-by'), null);
    assert.equal(h.headers.get('x-content-type-options'), 'nosniff');
    assert.equal(h.headers.get('x-frame-options'), 'DENY');
    assert.equal(h.headers.get('referrer-policy'), 'strict-origin-when-cross-origin');
    assert.ok(h.headers.get('strict-transport-security').includes('max-age=31536000'));
    const csp = h.headers.get('content-security-policy');
    assert.ok(csp.includes("default-src 'self'"));
    assert.equal(csp.includes('unsafe-inline'), false);
    assert.equal(csp.includes('unsafe-eval'), false);

    const r = await fetch(`${srv.baseUrl}/readyz`);
    assert.equal(r.status, 200);
    assert.deepEqual(await r.json(), { ok: true, status: 'ready' });
  } finally {
    await srv.close();
  }
});

test('/readyz returns 503 when Firestore times out or fails', async () => {
  const app = createApp({
    db: createMockDb({}, { delayReadyzMs: 200 }),
    auth: { verifyIdToken: async () => ({ uid: 'u1' }) },
    rateLimiter: new InMemoryRateLimitStore(),
    logger: createLogger(() => {}),
    readyzTimeoutMs: 50,
  });
  const srv = await startServer(app);
  try {
    const r = await fetch(`${srv.baseUrl}/readyz`);
    assert.equal(r.status, 503);
    const body = await r.json();
    assert.equal(body.ok, false);
    assert.equal(body.status, 'unavailable');
  } finally {
    await srv.close();
  }
});

test('Full device lifecycle: create -> claim -> sync -> update -> command nonce clear -> 429 throttle', async () => {
  const logs = [];
  const db = createMockDb();
  const app = createApp({
    db,
    auth: {
      verifyIdToken: async (tok) => {
        if (tok === 'valid-tok') return { uid: 'owner-1' };
        throw new Error('bad token');
      },
    },
    rateLimiter: new InMemoryRateLimitStore(),
    logger: createLogger((line) => logs.push(JSON.parse(line))),
  });
  const srv = await startServer(app);
  try {
    // 1. Create device
    const createRes = await fetch(`${srv.baseUrl}/api/admin/create`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ deviceName: '초등 태블릿' }),
    });
    assert.equal(createRes.status, 200);
    const created = await createRes.json();
    assert.equal(created.ok, true);
    assert.equal(created.deviceId.length, 4);
    assert.equal(created.pairingCode.length, 6);

    // 2. Claim requires valid Bearer token
    const claimNoTok = await fetch(`${srv.baseUrl}/api/admin/claim`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ deviceId: created.deviceId, pairingCode: created.pairingCode }),
    });
    assert.equal(claimNoTok.status, 401);

    const claimOk = await fetch(`${srv.baseUrl}/api/admin/claim`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', Authorization: 'Bearer valid-tok' },
      body: JSON.stringify({ deviceId: created.deviceId, pairingCode: created.pairingCode }),
    });
    assert.equal(claimOk.status, 200);

    // 3. Admin updates policy + queues remote command (setpin must be redacted in logs)
    const updRes = await fetch(`${srv.baseUrl}/api/admin/update`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        deviceId: created.deviceId,
        pairingCode: created.pairingCode,
        bedtimeEnabled: true,
        bedtimeStart: '22:30',
        bedtimeEnd: '07:00',
        command: 'setpin:9876',
      }),
    });
    assert.equal(updRes.status, 200);

    // Verify secret PIN is NOT leaked in structured logs
    const serializedLogs = JSON.stringify(logs);
    assert.equal(serializedLogs.includes('9876'), false);
    assert.equal(serializedLogs.includes(created.pairingCode), false);

    // 4. Device sync receives pendingCommand & nonce 1
    const sync1 = await fetch(`${srv.baseUrl}/api/device/sync`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        deviceId: created.deviceId,
        pairingCode: created.pairingCode,
        batteryPct: 88,
        installedApps: [{ packageName: 'com.dict.app', label: '사전', allowed: true, usedSec: 120 }],
      }),
    });
    assert.equal(sync1.status, 200);
    const s1 = await sync1.json();
    assert.equal(s1.commandNonce, 1);
    assert.equal(s1.pendingCommand, 'setpin:9876');

    // 5. Device acknowledges appliedNonce: 1 -> pendingCommand cleared
    const sync2 = await fetch(`${srv.baseUrl}/api/device/sync`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        deviceId: created.deviceId,
        pairingCode: created.pairingCode,
        appliedNonce: 1,
      }),
    });
    const s2 = await sync2.json();
    assert.equal(s2.pendingCommand, '');

    // 6. Invalid command rejected (400)
    const badCmd = await fetch(`${srv.baseUrl}/api/admin/update`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        deviceId: created.deviceId,
        pairingCode: created.pairingCode,
        command: 'evil:drop_table',
      }),
    });
    assert.equal(badCmd.status, 400);

    // 7. 10 bad pairing attempts -> 11th returns 429
    for (let i = 0; i < 10; i++) {
      const fail = await fetch(`${srv.baseUrl}/api/admin/device`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ deviceId: created.deviceId, pairingCode: 'WRONG1' }),
      });
      assert.equal(fail.status, 403);
    }
    const throttled = await fetch(`${srv.baseUrl}/api/admin/device`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ deviceId: created.deviceId, pairingCode: 'WRONG1' }),
    });
    assert.equal(throttled.status, 429);
    assert.ok(throttled.headers.get('retry-after'));
  } finally {
    await srv.close();
  }
});

test('Global error handler fails closed without leaking stack traces (SECURITY-09, SECURITY-15)', async () => {
  const app = createApp({
    db: createMockDb({}, { throwOnGet: true }),
    auth: { verifyIdToken: async () => ({ uid: 'u1' }) },
    rateLimiter: new InMemoryRateLimitStore(),
    logger: createLogger(() => {}),
  });
  const srv = await startServer(app);
  try {
    const res = await fetch(`${srv.baseUrl}/api/admin/device`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ deviceId: 'A1B2', pairingCode: 'XYZ123' }),
    });
    assert.equal(res.status, 500);
    const body = await res.json();
    assert.equal(body.error, 'Internal server error');
    assert.ok(body.requestId);
    assert.equal(JSON.stringify(body).includes('/internal/path'), false);
  } finally {
    await srv.close();
  }
});

test('Oversized JSON body (>256kb) is rejected with 413 (SECURITY-05)', async () => {
  const app = createApp({
    db: createMockDb(),
    auth: { verifyIdToken: async () => ({ uid: 'u1' }) },
    rateLimiter: new InMemoryRateLimitStore(),
    logger: createLogger(() => {}),
  });
  const srv = await startServer(app);
  try {
    const huge = 'x'.repeat(300 * 1024);
    const res = await fetch(`${srv.baseUrl}/api/device/sync`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ deviceId: 'A1B2', pairingCode: 'XYZ123', currentApp: huge }),
    });
    assert.equal(res.status, 413);
  } finally {
    await srv.close();
  }
});
