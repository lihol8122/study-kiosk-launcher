'use strict';

const test = require('node:test');
const assert = require('node:assert/strict');
const { InMemoryRateLimitStore, FirestoreRateLimitStore } = require('../src/rate-limiter');

function createMockFirestore() {
  const store = new Map();
  const makeRef = (col, id) => {
    const key = `${col}/${id}`;
    return {
      async get() {
        return {
          exists: store.has(key),
          data: () => (store.has(key) ? { ...store.get(key) } : undefined),
        };
      },
      async set(val) {
        store.set(key, { ...val });
      },
      async delete() {
        store.delete(key);
      },
    };
  };
  return {
    collection: (col) => ({
      doc: (id) => makeRef(col, id),
    }),
    async runTransaction(fn) {
      const tx = {
        get: (ref) => ref.get(),
        set: (ref, val) => ref.set(val),
      };
      return fn(tx);
    },
  };
}

test('InMemoryRateLimitStore locks after 10 auth failures and unlocks after window', async () => {
  let now = 1_000_000;
  const rl = new InMemoryRateLimitStore({ nowFn: () => now });
  const key = '1.2.3.4|A1B2';

  for (let i = 0; i < 9; i++) {
    await rl.recordAuthFailure(key);
    assert.equal((await rl.isAuthLocked(key)).locked, false);
  }
  await rl.recordAuthFailure(key);
  const locked = await rl.isAuthLocked(key);
  assert.equal(locked.locked, true);
  assert.ok(locked.retryAfterSec > 0);

  now += 10 * 60 * 1000 + 1;
  assert.equal((await rl.isAuthLocked(key)).locked, false);
});

test('InMemoryRateLimitStore blocks 11th create within 1 hour', async () => {
  let now = 2_000_000;
  const rl = new InMemoryRateLimitStore({ nowFn: () => now });
  for (let i = 0; i < 10; i++) {
    const res = await rl.checkAndRecordCreate('10.0.0.1');
    assert.equal(res.allowed, true);
  }
  const blocked = await rl.checkAndRecordCreate('10.0.0.1');
  assert.equal(blocked.allowed, false);
  assert.ok(blocked.retryAfterSec > 0);
});

test('FirestoreRateLimitStore shares distributed state across two instances', async () => {
  let now = 5_000_000;
  const sharedDb = createMockFirestore();
  const instanceA = new FirestoreRateLimitStore(sharedDb, { nowFn: () => now });
  const instanceB = new FirestoreRateLimitStore(sharedDb, { nowFn: () => now });
  const key = '9.9.9.9|DEV1';

  for (let i = 0; i < 5; i++) {
    await instanceA.recordAuthFailure(key);
    await instanceB.recordAuthFailure(key);
  }

  // Instance B sees the combined 10 failures from both Cloud Run instances.
  assert.equal((await instanceB.isAuthLocked(key)).locked, true);

  await instanceA.resetAuthFailures(key);
  assert.equal((await instanceB.isAuthLocked(key)).locked, false);
});
