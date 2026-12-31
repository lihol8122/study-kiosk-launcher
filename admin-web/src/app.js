'use strict';

const express = require('express');
const path = require('path');
const {
  isValidDeviceId,
  isValidPairingCode,
  isValidHhmm,
  safeEqual,
  sanitizeApps,
  sanitizeLocation,
  sanitizeCommand,
  mergeApps,
  randCode,
} = require('./validators');
const {
  createLogger,
  securityHeadersMiddleware,
  requestContextMiddleware,
  errorHandlerMiddleware,
} = require('./security-middleware');

const READYZ_TIMEOUT_MS = 3000;

function withTimeout(promise, timeoutMs) {
  return new Promise((resolve, reject) => {
    const timer = setTimeout(() => reject(new Error('Health check timeout')), timeoutMs);
    promise.then(
      (val) => { clearTimeout(timer); resolve(val); },
      (err) => { clearTimeout(timer); reject(err); }
    );
  });
}

function createApp({
  db,
  auth,
  rateLimiter,
  firebaseConfig = {},
  logger = createLogger(),
  publicDir = path.join(__dirname, '..', 'public'),
  nowFn = () => Date.now(),
  readyzTimeoutMs = READYZ_TIMEOUT_MS,
}) {
  const app = express();
  app.disable('x-powered-by');
  app.set('trust proxy', 1);

  app.use(securityHeadersMiddleware);
  app.use(requestContextMiddleware(logger));
  app.use(express.json({ limit: '256kb' }));
  app.use(express.static(publicDir, { dotfiles: 'ignore', index: 'index.html' }));

  // Shallow liveness probe (RESILIENCY-06)
  app.get('/healthz', (req, res) => {
    res.status(200).json({ ok: true, status: 'alive' });
  });

  // Deep readiness probe with Firestore timeout (RESILIENCY-06, RESILIENCY-10)
  app.get('/readyz', async (req, res) => {
    try {
      await withTimeout(db.collection('devices').limit(1).get(), readyzTimeoutMs);
      return res.status(200).json({ ok: true, status: 'ready' });
    } catch (err) {
      logger.error('readyz_failed', 'Firestore readiness probe failed', {
        requestId: req.requestId,
        errorName: err && err.name ? err.name : 'Error',
      });
      return res.status(503).json({ ok: false, status: 'unavailable', requestId: req.requestId });
    }
  });

  app.get('/api/config', (req, res) => {
    res.json(firebaseConfig);
  });

  async function loadAuthenticatedDevice(req) {
    const { deviceId, pairingCode } = req.body || {};
    if (!deviceId || !pairingCode || typeof deviceId !== 'string' || typeof pairingCode !== 'string') {
      return { status: 400, error: 'deviceId와 pairingCode가 필요합니다.' };
    }
    let cleanId = deviceId.trim().toUpperCase();
    const cleanCode = pairingCode.trim().toUpperCase();
    if (!isValidDeviceId(cleanId) || !isValidPairingCode(cleanCode)) {
      return { status: 400, error: '기기 ID 또는 페어링 코드 형식이 올바르지 않습니다.' };
    }

    const throttleKey = `${req.ip || 'unknown'}|${cleanId}`;
    const lockState = await rateLimiter.isAuthLocked(throttleKey, nowFn());
    if (lockState.locked) {
      logger.warn('auth_throttled', 'Pairing auth rate limit exceeded', {
        requestId: req.requestId,
        deviceId: cleanId,
        ip: req.ip || 'unknown',
        retryAfterSec: lockState.retryAfterSec,
      });
      return {
        status: 429,
        error: '인증 실패가 너무 많습니다. 잠시 후 다시 시도해 주세요.',
        retryAfterSec: lockState.retryAfterSec,
      };
    }

    let docRef = db.collection('devices').doc(cleanId);
    let snap = await docRef.get();
    if (!snap.exists && !cleanId.startsWith('TARGET-')) {
      const legacyId = 'TARGET-' + cleanId;
      const legacyRef = db.collection('devices').doc(legacyId);
      const legacySnap = await legacyRef.get();
      if (legacySnap.exists) {
        cleanId = legacyId;
        docRef = legacyRef;
        snap = legacySnap;
      }
    }

    if (!snap.exists) {
      await rateLimiter.recordAuthFailure(throttleKey, nowFn());
      logger.warn('auth_failure', 'Unknown deviceId', {
        requestId: req.requestId,
        deviceId: cleanId,
        ip: req.ip || 'unknown',
      });
      return { status: 404, error: '등록되지 않은 기기 ID입니다.' };
    }

    const data = snap.data() || {};
    if (!safeEqual(String(data.pairingCode || '').toUpperCase(), cleanCode)) {
      await rateLimiter.recordAuthFailure(throttleKey, nowFn());
      logger.warn('auth_failure', 'Pairing code mismatch', {
        requestId: req.requestId,
        deviceId: cleanId,
        ip: req.ip || 'unknown',
      });
      return { status: 403, error: '페어링 코드가 일치하지 않습니다.' };
    }

    return { status: 200, docRef, data, cleanId };
  }

  app.post('/api/device/sync', async (req, res, next) => {
    try {
      const { installedApps, appliedNonce, batteryPct, currentApp, location } = req.body || {};
      const pushLocal = req.body?.pushLocal === true;
      const authRes = await loadAuthenticatedDevice(req);
      if (authRes.status !== 200) {
        if (authRes.retryAfterSec) res.setHeader('Retry-After', String(authRes.retryAfterSec));
        return res.status(authRes.status).json({ error: authRes.error, requestId: req.requestId });
      }
      const { docRef, data, cleanId } = authRes;

      const nowIso = new Date(nowFn()).toISOString();
      const updates = { lastSeenAt: nowIso };
      if (typeof batteryPct === 'number' && Number.isFinite(batteryPct) && batteryPct >= -1 && batteryPct <= 100) {
        updates.batteryPct = Math.round(batteryPct);
      }
      if (typeof currentApp === 'string') {
        updates.currentApp = currentApp.slice(0, 80);
      }
      const cleanLoc = sanitizeLocation(location, nowIso);
      if (cleanLoc) {
        updates.location = cleanLoc;
      }

      if (Array.isArray(installedApps)) {
        updates.apps = mergeApps(data.apps, installedApps, pushLocal);
      }

      if (pushLocal) {
        if (typeof req.body.kioskLocked === 'boolean') updates.kioskLocked = req.body.kioskLocked;
        if (typeof req.body.linkBlocked === 'boolean') updates.linkBlocked = req.body.linkBlocked;
        updates.updatedAt = nowIso;
      }
      const effective = { ...data, ...updates };

      let activeCommand = data.pendingCommand || '';
      const currentNonce = Number(data.commandNonce || 0);
      if (typeof appliedNonce === 'number' && appliedNonce >= currentNonce && activeCommand) {
        updates.pendingCommand = '';
        activeCommand = '';
      }

      await docRef.update(updates);

      return res.json({
        ok: true,
        localApplied: pushLocal,
        deviceName: data.deviceName || cleanId,
        kioskLocked: effective.kioskLocked !== false,
        linkBlocked: effective.linkBlocked !== false,
        bedtimeEnabled: Boolean(data.bedtimeEnabled),
        bedtimeStart: data.bedtimeStart || '23:00',
        bedtimeEnd: data.bedtimeEnd || '07:00',
        commandNonce: currentNonce,
        pendingCommand: activeCommand,
        apps: updates.apps || data.apps || [],
      });
    } catch (err) {
      return next(err);
    }
  });

  app.post('/api/admin/device', async (req, res, next) => {
    try {
      const authRes = await loadAuthenticatedDevice(req);
      if (authRes.status !== 200) {
        if (authRes.retryAfterSec) res.setHeader('Retry-After', String(authRes.retryAfterSec));
        return res.status(authRes.status).json({ error: authRes.error, requestId: req.requestId });
      }
      const { data, cleanId } = authRes;
      return res.json({
        ok: true,
        deviceId: cleanId,
        deviceName: data.deviceName || cleanId,
        kioskLocked: data.kioskLocked !== false,
        linkBlocked: data.linkBlocked !== false,
        bedtimeEnabled: Boolean(data.bedtimeEnabled),
        bedtimeStart: data.bedtimeStart || '23:00',
        bedtimeEnd: data.bedtimeEnd || '07:00',
        batteryPct: typeof data.batteryPct === 'number' ? data.batteryPct : -1,
        currentApp: data.currentApp || '',
        location: data.location || null,
        lastSeenAt: data.lastSeenAt || '',
        apps: Array.isArray(data.apps) ? data.apps : [],
      });
    } catch (err) {
      return next(err);
    }
  });

  app.post('/api/admin/update', async (req, res, next) => {
    try {
      const {
        kioskLocked, linkBlocked,
        bedtimeEnabled, bedtimeStart, bedtimeEnd,
        apps, command,
      } = req.body || {};
      const authRes = await loadAuthenticatedDevice(req);
      if (authRes.status !== 200) {
        if (authRes.retryAfterSec) res.setHeader('Retry-After', String(authRes.retryAfterSec));
        return res.status(authRes.status).json({ error: authRes.error, requestId: req.requestId });
      }
      const { docRef, data, cleanId } = authRes;

      const updates = { updatedAt: new Date(nowFn()).toISOString() };
      if (typeof kioskLocked === 'boolean') updates.kioskLocked = kioskLocked;
      if (typeof linkBlocked === 'boolean') updates.linkBlocked = linkBlocked;
      if (typeof bedtimeEnabled === 'boolean') updates.bedtimeEnabled = bedtimeEnabled;
      for (const [key, value] of [['bedtimeStart', bedtimeStart], ['bedtimeEnd', bedtimeEnd]]) {
        if (value === undefined || value === null) continue;
        if (!isValidHhmm(value)) {
          return res.status(400).json({ error: '취침 시간은 HH:MM 형식(예: 23:00)으로 입력해 주세요.', requestId: req.requestId });
        }
        updates[key] = value.trim();
      }
      if (Array.isArray(apps)) {
        updates.apps = sanitizeApps(apps);
      }

      if (command !== undefined && command !== null) {
        const cleanCommand = sanitizeCommand(command);
        if (!cleanCommand) {
          return res.status(400).json({ error: '유효하지 않은 원격 명령 형식입니다.', requestId: req.requestId });
        }
        updates.pendingCommand = cleanCommand;
        updates.commandNonce = Number(data.commandNonce || 0) + 1;
        logger.info('remote_command_queued', 'Remote command queued', {
          requestId: req.requestId,
          deviceId: cleanId,
          command: cleanCommand,
          commandNonce: updates.commandNonce,
        });
      }

      await docRef.update(updates);
      return res.json({ ok: true });
    } catch (err) {
      return next(err);
    }
  });

  app.post('/api/admin/create', async (req, res, next) => {
    try {
      const ip = req.ip || 'unknown';
      const limit = await rateLimiter.checkAndRecordCreate(ip, nowFn());
      if (!limit.allowed) {
        res.setHeader('Retry-After', String(limit.retryAfterSec));
        logger.warn('create_throttled', 'Device creation rate limit exceeded', {
          requestId: req.requestId,
          ip,
          retryAfterSec: limit.retryAfterSec,
        });
        return res.status(429).json({
          error: '기기 발급 요청이 너무 많습니다. 잠시 후 다시 시도해 주세요.',
          requestId: req.requestId,
        });
      }

      const rawName = typeof req.body?.deviceName === 'string' ? req.body.deviceName.trim() : '';
      const deviceName = (rawName || '학습 기기').slice(0, 40);
      const nowIso = new Date(nowFn()).toISOString();

      let deviceId = '';
      for (let attempt = 0; attempt < 5; attempt++) {
        const candidate = randCode(4);
        const snap = await db.collection('devices').doc(candidate).get();
        if (!snap.exists) {
          deviceId = candidate;
          break;
        }
      }
      if (!deviceId) {
        return res.status(500).json({ error: '기기 ID 생성에 실패했습니다. 다시 시도해 주세요.', requestId: req.requestId });
      }

      const pairingCode = randCode(6);
      await db.collection('devices').doc(deviceId).set({
        ownerId: '',
        deviceName,
        pairingCode,
        kioskLocked: true,
        linkBlocked: true,
        bedtimeEnabled: false,
        bedtimeStart: '23:00',
        bedtimeEnd: '07:00',
        batteryPct: -1,
        currentApp: '',
        commandNonce: 0,
        pendingCommand: '',
        apps: [],
        lastSeenAt: '',
        updatedAt: nowIso,
      });

      logger.info('device_created', 'New device provisioned', { requestId: req.requestId, deviceId });
      return res.json({ ok: true, deviceId, pairingCode, deviceName });
    } catch (err) {
      return next(err);
    }
  });

  app.post('/api/admin/claim', async (req, res, next) => {
    try {
      const authHeader = req.headers.authorization || '';
      const token = authHeader.startsWith('Bearer ') ? authHeader.slice(7).trim() : '';
      if (!token) {
        return res.status(401).json({ error: '로그인이 필요합니다.', requestId: req.requestId });
      }
      let decoded;
      try {
        decoded = await auth.verifyIdToken(token);
      } catch (_tokenErr) {
        logger.warn('token_invalid', 'Invalid Firebase ID token on claim', { requestId: req.requestId });
        return res.status(401).json({ error: '로그인이 만료되었습니다. 다시 로그인해 주세요.', requestId: req.requestId });
      }

      const authRes = await loadAuthenticatedDevice(req);
      if (authRes.status !== 200) {
        if (authRes.retryAfterSec) res.setHeader('Retry-After', String(authRes.retryAfterSec));
        return res.status(authRes.status).json({ error: authRes.error, requestId: req.requestId });
      }
      const { docRef, data, cleanId } = authRes;
      if (data.ownerId && data.ownerId !== decoded.uid) {
        logger.warn('claim_forbidden', 'Device already owned by another account', {
          requestId: req.requestId,
          deviceId: cleanId,
        });
        return res.status(403).json({ error: '이미 다른 Google 계정에 연결된 기기입니다.', requestId: req.requestId });
      }
      await docRef.update({ ownerId: decoded.uid, updatedAt: new Date(nowFn()).toISOString() });
      logger.info('device_claimed', 'Device claimed by account', { requestId: req.requestId, deviceId: cleanId });
      return res.json({ ok: true, deviceId: cleanId });
    } catch (err) {
      return next(err);
    }
  });

  app.get('*', (req, res) => {
    res.sendFile(path.join(publicDir, 'index.html'));
  });

  app.use(errorHandlerMiddleware(logger));

  return app;
}

module.exports = { createApp };
