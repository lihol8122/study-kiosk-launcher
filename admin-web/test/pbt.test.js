'use strict';

const test = require('node:test');
const assert = require('node:assert/strict');
const fc = require('fast-check');
const { sanitizeApp, mergeApps, safeEqual, MAX_APPS } = require('../src/validators');
const { redactSensitive } = require('../src/security-middleware');
const { InMemoryRateLimitStore } = require('../src/rate-limiter');

// Deterministic seed support for CI reproducibility (PBT-08)
const PBT_SEED = process.env.FC_SEED ? Number(process.env.FC_SEED) : undefined;
const FC_OPTS = PBT_SEED !== undefined ? { numRuns: 100, seed: PBT_SEED } : { numRuns: 100 };

// Reusable domain-specific generators (PBT-07)
const validPackageNameArb = fc
  .array(fc.stringMatching(/^[a-z][a-z0-9]{0,7}$/), { minLength: 2, maxLength: 4 })
  .map((parts) => parts.join('.'));

const rawAppArb = fc.record({
  packageName: validPackageNameArb,
  label: fc.oneof(fc.string({ minLength: 0, maxLength: 120 }), fc.constant('   ')),
  allowed: fc.boolean(),
  sessionLimitMin: fc.integer({ min: -500, max: 5000 }),
  dailyLimitMin: fc.integer({ min: -500, max: 5000 }),
  bgAudio: fc.boolean(),
  remainingSec: fc.integer({ min: -500, max: 200000 }),
  usedSec: fc.integer({ min: -500, max: 200000 }),
});

test('PBT-03 & PBT-04: sanitizeApp is idempotent and always satisfies numeric/string invariants', () => {
  fc.assert(
    fc.property(rawAppArb, (raw) => {
      const once = sanitizeApp(raw);
      assert.ok(once !== null);
      assert.ok(once.sessionLimitMin >= 0 && once.sessionLimitMin <= 1440);
      assert.ok(once.dailyLimitMin >= 0 && once.dailyLimitMin <= 1440);
      assert.ok(once.remainingSec >= -1 && once.remainingSec <= 86400);
      assert.ok(once.usedSec >= 0 && once.usedSec <= 86400);
      assert.ok(once.label.length >= 1 && once.label.length <= 80);

      // Idempotence: f(f(x)) === f(x)
      const twice = sanitizeApp(once);
      assert.deepEqual(twice, once);
    }),
    FC_OPTS
  );
});

test('PBT-03: mergeApps enforces unique packageNames, MAX_APPS cap, and server policy precedence', () => {
  fc.assert(
    fc.property(
      fc.array(rawAppArb, { maxLength: 30 }),
      fc.array(rawAppArb, { maxLength: 30 }),
      fc.boolean(),
      (existing, incoming, pushLocal) => {
        const merged = mergeApps(existing, incoming, pushLocal);
        assert.ok(merged.length <= MAX_APPS);

        const pkgs = merged.map((a) => a.packageName);
        assert.equal(new Set(pkgs).size, pkgs.length, 'packageNames must be unique');

        const existingMap = new Map();
        for (const e of existing) {
          const clean = sanitizeApp(e);
          if (clean) existingMap.set(clean.packageName, clean);
        }

        if (!pushLocal) {
          for (const item of merged) {
            const prev = existingMap.get(item.packageName);
            if (prev) {
              assert.equal(item.allowed, prev.allowed);
              assert.equal(item.sessionLimitMin, prev.sessionLimitMin);
              assert.equal(item.dailyLimitMin, prev.dailyLimitMin);
              assert.equal(item.bgAudio, prev.bgAudio);
            }
          }
        }
      }
    ),
    FC_OPTS
  );
});

test('PBT-03: safeEqual matches strict string equality and is symmetric', () => {
  fc.assert(
    fc.property(fc.string({ maxLength: 64 }), fc.string({ maxLength: 64 }), (a, b) => {
      assert.equal(safeEqual(a, b), a === b);
      assert.equal(safeEqual(a, b), safeEqual(b, a));
      assert.equal(safeEqual(a, a), true);
    }),
    FC_OPTS
  );
});

test('PBT-03: redactSensitive never leaks sensitive secret values in serialized output', () => {
  const secretArb = fc.stringMatching(/^[A-Za-z0-9]{8,24}$/);
  fc.assert(
    fc.property(secretArb, secretArb, secretArb, (pairingCode, pin, token) => {
      const payload = {
        deviceId: 'DEV1',
        pairingCode,
        pin,
        nested: { authorization: `Bearer ${token}`, command: `setpin:${pin}` },
      };
      const out = JSON.stringify(redactSensitive(payload));
      assert.equal(out.includes(pairingCode), false);
      assert.equal(out.includes(pin), false);
      assert.equal(out.includes(token), false);
    }),
    FC_OPTS
  );
});

test('PBT-06: InMemoryRateLimitStore matches simplified reference model across arbitrary command sequences', async () => {
  const WINDOW_MS = 10 * 60 * 1000;
  const MAX_FAILS = 10;

  const opArb = fc.oneof(
    fc.constant({ type: 'fail' }),
    fc.constant({ type: 'reset' }),
    fc.record({ type: fc.constant('advance'), ms: fc.integer({ min: 0, max: WINDOW_MS + 5000 }) })
  );

  await fc.assert(
    fc.asyncProperty(fc.array(opArb, { minLength: 0, maxLength: 40 }), async (ops) => {
      let now = 1_000_000;
      const sut = new InMemoryRateLimitStore({
        maxAuthFailures: MAX_FAILS,
        authWindowMs: WINDOW_MS,
        nowFn: () => now,
      });

      // Reference model state
      let modelCount = 0;
      let modelResetAt = 0;
      const key = '1.1.1.1|TEST';

      for (const op of ops) {
        if (op.type === 'advance') {
          now += op.ms;
          if (now >= modelResetAt) {
            modelCount = 0;
            modelResetAt = 0;
          }
        } else if (op.type === 'reset') {
          await sut.resetAuthFailures(key);
          modelCount = 0;
          modelResetAt = 0;
        } else if (op.type === 'fail') {
          await sut.recordAuthFailure(key);
          if (modelCount === 0 || now >= modelResetAt) {
            modelCount = 1;
            modelResetAt = now + WINDOW_MS;
          } else {
            modelCount += 1;
          }
        }

        const expectedLocked = modelCount >= MAX_FAILS && now < modelResetAt;
        const actual = await sut.isAuthLocked(key);
        assert.equal(actual.locked, expectedLocked);
      }
    }),
    FC_OPTS
  );
});
