'use strict';

const crypto = require('crypto');

const DEFAULT_MAX_AUTH_FAILURES = 10;
const DEFAULT_AUTH_WINDOW_MS = 10 * 60 * 1000; // 10 minutes
const DEFAULT_MAX_CREATES_PER_HOUR = 10;
const DEFAULT_CREATE_WINDOW_MS = 60 * 60 * 1000; // 60 minutes

function hashKey(scope, rawKey) {
  return crypto.createHash('sha256').update(`${scope}:${String(rawKey)}`).digest('hex');
}

/**
 * In-memory RateLimitStore for local development and unit/integration tests.
 */
class InMemoryRateLimitStore {
  constructor(options = {}) {
    this.maxAuthFailures = options.maxAuthFailures || DEFAULT_MAX_AUTH_FAILURES;
    this.authWindowMs = options.authWindowMs || DEFAULT_AUTH_WINDOW_MS;
    this.maxCreates = options.maxCreates || DEFAULT_MAX_CREATES_PER_HOUR;
    this.createWindowMs = options.createWindowMs || DEFAULT_CREATE_WINDOW_MS;
    this.nowFn = options.nowFn || (() => Date.now());
    this.authFailures = new Map();
    this.createCounts = new Map();
  }

  _pruneIfLarge(map, now) {
    if (map.size > 10000) {
      for (const [k, v] of map) {
        if (now >= v.resetAt) map.delete(k);
      }
    }
  }

  async isAuthLocked(key, nowMs) {
    const now = typeof nowMs === 'number' ? nowMs : this.nowFn();
    const rec = this.authFailures.get(key);
    if (!rec) return { locked: false, retryAfterSec: 0 };
    if (now >= rec.resetAt) {
      this.authFailures.delete(key);
      return { locked: false, retryAfterSec: 0 };
    }
    if (rec.count >= this.maxAuthFailures) {
      return { locked: true, retryAfterSec: Math.max(1, Math.ceil((rec.resetAt - now) / 1000)) };
    }
    return { locked: false, retryAfterSec: 0 };
  }

  async recordAuthFailure(key, nowMs) {
    const now = typeof nowMs === 'number' ? nowMs : this.nowFn();
    const rec = this.authFailures.get(key);
    if (!rec || now >= rec.resetAt) {
      const next = { count: 1, resetAt: now + this.authWindowMs };
      this.authFailures.set(key, next);
      this._pruneIfLarge(this.authFailures, now);
      return { count: next.count, locked: next.count >= this.maxAuthFailures };
    }
    rec.count += 1;
    this._pruneIfLarge(this.authFailures, now);
    return { count: rec.count, locked: rec.count >= this.maxAuthFailures };
  }

  async resetAuthFailures(key) {
    this.authFailures.delete(key);
  }

  async checkAndRecordCreate(ip, nowMs) {
    const now = typeof nowMs === 'number' ? nowMs : this.nowFn();
    const rec = this.createCounts.get(ip);
    if (!rec || now >= rec.resetAt) {
      const next = { count: 1, resetAt: now + this.createWindowMs };
      this.createCounts.set(ip, next);
      this._pruneIfLarge(this.createCounts, now);
      return { allowed: true, count: 1, retryAfterSec: 0 };
    }
    if (rec.count >= this.maxCreates) {
      return {
        allowed: false,
        count: rec.count,
        retryAfterSec: Math.max(1, Math.ceil((rec.resetAt - now) / 1000)),
      };
    }
    rec.count += 1;
    this._pruneIfLarge(this.createCounts, now);
    return { allowed: true, count: rec.count, retryAfterSec: 0 };
  }
}

/**
 * Distributed RateLimitStore backed by Cloud Firestore collection `rate_limits/{sha256}`.
 * Safe across multiple Cloud Run instances; protected by firestore.rules (server-only).
 */
class FirestoreRateLimitStore {
  constructor(db, options = {}) {
    this.db = db;
    this.collectionName = options.collectionName || 'rate_limits';
    this.maxAuthFailures = options.maxAuthFailures || DEFAULT_MAX_AUTH_FAILURES;
    this.authWindowMs = options.authWindowMs || DEFAULT_AUTH_WINDOW_MS;
    this.maxCreates = options.maxCreates || DEFAULT_MAX_CREATES_PER_HOUR;
    this.createWindowMs = options.createWindowMs || DEFAULT_CREATE_WINDOW_MS;
    this.nowFn = options.nowFn || (() => Date.now());
  }

  _docRef(scope, key) {
    return this.db.collection(this.collectionName).doc(hashKey(scope, key));
  }

  async isAuthLocked(key, nowMs) {
    const now = typeof nowMs === 'number' ? nowMs : this.nowFn();
    const snap = await this._docRef('auth', key).get();
    if (!snap.exists) return { locked: false, retryAfterSec: 0 };
    const data = snap.data() || {};
    const resetAt = Number(data.resetAt || 0);
    const count = Number(data.count || 0);
    if (now >= resetAt) return { locked: false, retryAfterSec: 0 };
    if (count >= this.maxAuthFailures) {
      return { locked: true, retryAfterSec: Math.max(1, Math.ceil((resetAt - now) / 1000)) };
    }
    return { locked: false, retryAfterSec: 0 };
  }

  async recordAuthFailure(key, nowMs) {
    const now = typeof nowMs === 'number' ? nowMs : this.nowFn();
    const ref = this._docRef('auth', key);
    return this.db.runTransaction(async (tx) => {
      const snap = await tx.get(ref);
      const data = snap.exists ? snap.data() || {} : null;
      let count = 1;
      let resetAt = now + this.authWindowMs;
      if (data && now < Number(data.resetAt || 0)) {
        count = Number(data.count || 0) + 1;
        resetAt = Number(data.resetAt);
      }
      tx.set(ref, { scope: 'auth', count, resetAt, updatedAt: new Date(now).toISOString() });
      return { count, locked: count >= this.maxAuthFailures };
    });
  }

  async resetAuthFailures(key) {
    await this._docRef('auth', key).delete();
  }

  async checkAndRecordCreate(ip, nowMs) {
    const now = typeof nowMs === 'number' ? nowMs : this.nowFn();
    const ref = this._docRef('create', ip);
    return this.db.runTransaction(async (tx) => {
      const snap = await tx.get(ref);
      const data = snap.exists ? snap.data() || {} : null;
      if (!data || now >= Number(data.resetAt || 0)) {
        const resetAt = now + this.createWindowMs;
        tx.set(ref, { scope: 'create', count: 1, resetAt, updatedAt: new Date(now).toISOString() });
        return { allowed: true, count: 1, retryAfterSec: 0 };
      }
      const currentCount = Number(data.count || 0);
      const resetAt = Number(data.resetAt);
      if (currentCount >= this.maxCreates) {
        return {
          allowed: false,
          count: currentCount,
          retryAfterSec: Math.max(1, Math.ceil((resetAt - now) / 1000)),
        };
      }
      const nextCount = currentCount + 1;
      tx.set(ref, { scope: 'create', count: nextCount, resetAt, updatedAt: new Date(now).toISOString() });
      return { allowed: true, count: nextCount, retryAfterSec: 0 };
    });
  }
}

module.exports = {
  DEFAULT_MAX_AUTH_FAILURES,
  DEFAULT_AUTH_WINDOW_MS,
  DEFAULT_MAX_CREATES_PER_HOUR,
  DEFAULT_CREATE_WINDOW_MS,
  hashKey,
  InMemoryRateLimitStore,
  FirestoreRateLimitStore,
};
