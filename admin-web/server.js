const express = require('express');
const path = require('path');
const fs = require('fs');
const crypto = require('crypto');
const admin = require('firebase-admin');

const firebaseConfig = JSON.parse(
  fs.readFileSync(path.join(__dirname, 'firebase-applet-config.json'), 'utf8')
);

const adminApp = admin.initializeApp({
  projectId: firebaseConfig.projectId,
});

const { getFirestore } = require('firebase-admin/firestore');
const db = getFirestore(adminApp, firebaseConfig.firestoreDatabaseId);

const app = express();
// Cloud Run sits behind exactly one Google front-end proxy; needed for a real req.ip.
app.set('trust proxy', 1);
app.use(express.json({ limit: '1mb' }));
app.use(express.static(path.join(__dirname, 'public')));

app.get('/api/config', (req, res) => {
  res.json(firebaseConfig);
});

const DEVICE_ID_RE = /^[A-Z0-9-]{4,32}$/;
const PAIRING_CODE_RE = /^[A-Z0-9]{4,16}$/;
const PACKAGE_NAME_RE = /^[A-Za-z0-9._]{1,255}$/;
const HHMM_RE = /^([01]?\d|2[0-3]):[0-5]\d$/;
const MAX_APPS = 250;

// ---- Pairing-code brute-force throttle (in-memory, per instance) ----
const MAX_AUTH_FAILURES = 10;
const AUTH_FAILURE_WINDOW_MS = 10 * 60 * 1000;
// Keyed by client IP + device ID: a stale device that keeps syncing with a dead code
// must not lock the rest of the household (same NAT IP) out of their other devices.
const authFailures = new Map(); // "ip|deviceId" -> { count, resetAt }

function isAuthBlocked(key) {
  const rec = authFailures.get(key);
  if (!rec) return false;
  if (Date.now() > rec.resetAt) {
    authFailures.delete(key);
    return false;
  }
  return rec.count >= MAX_AUTH_FAILURES;
}

function recordAuthFailure(key) {
  const now = Date.now();
  const rec = authFailures.get(key);
  if (!rec || now > rec.resetAt) {
    authFailures.set(key, { count: 1, resetAt: now + AUTH_FAILURE_WINDOW_MS });
  } else {
    rec.count += 1;
  }
  if (authFailures.size > 10000) {
    for (const [key, value] of authFailures) {
      if (now > value.resetAt) authFailures.delete(key);
    }
  }
}

function safeEqual(a, b) {
  const ha = crypto.createHash('sha256').update(String(a)).digest();
  const hb = crypto.createHash('sha256').update(String(b)).digest();
  return crypto.timingSafeEqual(ha, hb);
}

function clampInt(value, min, max, fallback) {
  const n = Number(value);
  if (!Number.isFinite(n)) return fallback;
  return Math.min(max, Math.max(min, Math.round(n)));
}

/** Normalises one app entry so nothing malformed (or script-bearing) reaches Firestore / the dashboard. */
function sanitizeApp(raw) {
  if (!raw || typeof raw !== 'object') return null;
  const packageName = typeof raw.packageName === 'string' ? raw.packageName : '';
  if (!PACKAGE_NAME_RE.test(packageName)) return null;
  const label = (typeof raw.label === 'string' && raw.label.trim() ? raw.label.trim() : packageName).slice(0, 80);
  return {
    packageName,
    label,
    allowed: Boolean(raw.allowed),
    sessionLimitMin: clampInt(raw.sessionLimitMin, 0, 1440, 0),
    dailyLimitMin: clampInt(raw.dailyLimitMin, 0, 1440, 0),
    bgAudio: Boolean(raw.bgAudio),
    remainingSec: clampInt(raw.remainingSec, -1, 86400, -1),
    usedSec: clampInt(raw.usedSec, 0, 86400, 0),
  };
}

async function loadAuthenticatedDevice(req) {
  const { deviceId, pairingCode } = req.body || {};
  if (!deviceId || !pairingCode || typeof deviceId !== 'string' || typeof pairingCode !== 'string') {
    return { status: 400, error: 'deviceId와 pairingCode가 필요합니다.' };
  }
  let cleanId = deviceId.trim().toUpperCase();
  const cleanCode = pairingCode.trim().toUpperCase();
  if (!DEVICE_ID_RE.test(cleanId) || !PAIRING_CODE_RE.test(cleanCode)) {
    return { status: 400, error: '기기 ID 또는 페어링 코드 형식이 올바르지 않습니다.' };
  }
  const throttleKey = (req.ip || 'unknown') + '|' + cleanId;
  if (isAuthBlocked(throttleKey)) {
    return { status: 429, error: '인증 실패가 너무 많습니다. 잠시 후 다시 시도해 주세요.' };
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
    recordAuthFailure(throttleKey);
    return { status: 404, error: '등록되지 않은 기기 ID입니다.' };
  }
  const data = snap.data() || {};
  if (!safeEqual(String(data.pairingCode || '').toUpperCase(), cleanCode)) {
    recordAuthFailure(throttleKey);
    return { status: 403, error: '페어링 코드가 일치하지 않습니다.' };
  }
  return { status: 200, docRef, data, cleanId };
}

/**
 * Called by the managed Study Kiosk launcher every ~20s and on resume.
 */
app.post('/api/device/sync', async (req, res) => {
  try {
    const { installedApps, appliedNonce, batteryPct, currentApp, location } = req.body || {};
    // pushLocal: the phone's admin menu changed policy since the last sync, so its values win this round.
    const pushLocal = req.body?.pushLocal === true;
    const authRes = await loadAuthenticatedDevice(req);
    if (authRes.status !== 200) {
      return res.status(authRes.status).json({ error: authRes.error });
    }
    const { docRef, data, cleanId } = authRes;

    const nowIso = new Date().toISOString();
    const updates = { lastSeenAt: nowIso };
    if (typeof batteryPct === 'number' && batteryPct >= -1 && batteryPct <= 100) {
      updates.batteryPct = Math.round(batteryPct);
    }
    if (typeof currentApp === 'string') {
      updates.currentApp = currentApp.slice(0, 80);
    }
    if (location && typeof location === 'object'
      && typeof location.lat === 'number' && location.lat >= -90 && location.lat <= 90
      && typeof location.lng === 'number' && location.lng >= -180 && location.lng <= 180) {
      const acc = (typeof location.accuracy === 'number' && location.accuracy >= 0 && location.accuracy <= 100000)
        ? Math.round(location.accuracy)
        : 0;
      updates.location = {
        lat: Number(location.lat.toFixed(6)),
        lng: Number(location.lng.toFixed(6)),
        accuracy: acc,
        updatedAt: typeof location.updatedAt === 'string' ? location.updatedAt.slice(0, 64) : nowIso,
      };
    }

    if (Array.isArray(installedApps)) {
      const existingByPkg = new Map();
      if (Array.isArray(data.apps)) {
        for (const item of data.apps) {
          if (item && item.packageName) {
            existingByPkg.set(item.packageName, item);
          }
        }
      }

      const merged = [];
      const seen = new Set();
      for (const rawApp of installedApps) {
        if (merged.length >= MAX_APPS) break;
        const phoneApp = sanitizeApp(rawApp);
        if (!phoneApp || seen.has(phoneApp.packageName)) continue;
        seen.add(phoneApp.packageName);
        const prev = pushLocal ? null : sanitizeApp(existingByPkg.get(phoneApp.packageName));
        // Policy fields come from the server copy unless the phone is pushing local changes;
        // usage counters (remainingSec / usedSec) always come from the phone.
        merged.push({
          packageName: phoneApp.packageName,
          label: phoneApp.label,
          allowed: prev ? prev.allowed : phoneApp.allowed,
          sessionLimitMin: prev ? prev.sessionLimitMin : phoneApp.sessionLimitMin,
          dailyLimitMin: prev ? prev.dailyLimitMin : phoneApp.dailyLimitMin,
          bgAudio: prev ? prev.bgAudio : phoneApp.bgAudio,
          remainingSec: phoneApp.remainingSec,
          usedSec: phoneApp.usedSec,
        });
      }
      updates.apps = merged;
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
    console.error('Device sync error:', err);
    return res.status(500).json({ error: '서버 동기화 중 오류가 발생했습니다.' });
  }
});

/**
 * Called by StudyKioskAdmin Android APK to read current device status & apps.
 */
app.post('/api/admin/device', async (req, res) => {
  try {
    const authRes = await loadAuthenticatedDevice(req);
    if (authRes.status !== 200) {
      return res.status(authRes.status).json({ error: authRes.error });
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
    console.error('Admin device fetch error:', err);
    return res.status(500).json({ error: '기기 정보 조회 중 오류가 발생했습니다.' });
  }
});

/**
 * Called by StudyKioskAdmin Android APK to update policies or queue a remote command.
 */
app.post('/api/admin/update', async (req, res) => {
  try {
    const {
      kioskLocked, linkBlocked,
      bedtimeEnabled, bedtimeStart, bedtimeEnd,
      apps, command,
    } = req.body || {};
    const authRes = await loadAuthenticatedDevice(req);
    if (authRes.status !== 200) {
      return res.status(authRes.status).json({ error: authRes.error });
    }
    const { docRef, data } = authRes;

    const updates = { updatedAt: new Date().toISOString() };
    if (typeof kioskLocked === 'boolean') updates.kioskLocked = kioskLocked;
    if (typeof linkBlocked === 'boolean') updates.linkBlocked = linkBlocked;
    if (typeof bedtimeEnabled === 'boolean') updates.bedtimeEnabled = bedtimeEnabled;
    for (const [key, value] of [['bedtimeStart', bedtimeStart], ['bedtimeEnd', bedtimeEnd]]) {
      if (value === undefined || value === null) continue;
      if (typeof value !== 'string' || !HHMM_RE.test(value.trim())) {
        return res.status(400).json({ error: '취침 시간은 HH:MM 형식(예: 23:00)으로 입력해 주세요.' });
      }
      updates[key] = value.trim();
    }
    if (Array.isArray(apps)) {
      const cleanApps = [];
      const seen = new Set();
      for (const rawApp of apps) {
        if (cleanApps.length >= MAX_APPS) break;
        const clean = sanitizeApp(rawApp);
        if (!clean || seen.has(clean.packageName)) continue;
        seen.add(clean.packageName);
        cleanApps.push(clean);
      }
      updates.apps = cleanApps;
    }

    if (command !== undefined && command !== null) {
      const cleanCommand = typeof command === 'string' ? command.trim() : '';
      if (!cleanCommand || cleanCommand.length > 200) {
        return res.status(400).json({ error: '명령이 비어 있거나 너무 깁니다 (최대 200자).' });
      }
      updates.pendingCommand = cleanCommand;
      updates.commandNonce = Number(data.commandNonce || 0) + 1;
    }

    await docRef.update(updates);
    return res.json({ ok: true });
  } catch (err) {
    console.error('Admin update error:', err);
    return res.status(500).json({ error: '설정 저장 중 오류가 발생했습니다.' });
  }
});

function randCode(len) {
  const chars = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789';
  let out = '';
  for (let i = 0; i < len; i++) {
    out += chars[crypto.randomInt(chars.length)];
  }
  return out;
}

/**
 * Called by StudyKioskAdmin Android APK to issue a new TARGET-XXXX device & pairing code directly.
 */
const MAX_CREATES_PER_HOUR = 10;
const createCounts = new Map(); // ip -> { count, resetAt }

app.post('/api/admin/create', async (req, res) => {
  try {
    const ip = req.ip || 'unknown';
    const now = Date.now();
    const rec = createCounts.get(ip);
    if (!rec || now > rec.resetAt) {
      createCounts.set(ip, { count: 1, resetAt: now + 60 * 60 * 1000 });
    } else if (rec.count >= MAX_CREATES_PER_HOUR) {
      return res.status(429).json({ error: '기기 발급 요청이 너무 많습니다. 잠시 후 다시 시도해 주세요.' });
    } else {
      rec.count += 1;
    }
    if (createCounts.size > 10000) {
      for (const [key, value] of createCounts) {
        if (now > value.resetAt) createCounts.delete(key);
      }
    }

    const rawName = typeof req.body?.deviceName === 'string' ? req.body.deviceName.trim() : '';
    const deviceName = (rawName || '학습 기기').slice(0, 40);
    const nowIso = new Date().toISOString();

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
      return res.status(500).json({ error: '기기 ID 생성에 실패했습니다. 다시 시도해 주세요.' });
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

    return res.json({ ok: true, deviceId, pairingCode, deviceName });
  } catch (err) {
    console.error('Admin create device error:', err);
    return res.status(500).json({ error: '새 기기 발급 중 오류가 발생했습니다.' });
  }
});

/**
 * Called by the web dashboard (with Firebase ID token) to link an APK-created device to the signed-in Google account.
 */
app.post('/api/admin/claim', async (req, res) => {
  try {
    const authHeader = req.headers.authorization || '';
    const token = authHeader.startsWith('Bearer ') ? authHeader.slice(7).trim() : '';
    if (!token) {
      return res.status(401).json({ error: '로그인이 필요합니다.' });
    }
    let decoded;
    try {
      decoded = await admin.auth().verifyIdToken(token);
    } catch (tokenErr) {
      return res.status(401).json({ error: '로그인이 만료되었습니다. 다시 로그인해 주세요.' });
    }
    const authRes = await loadAuthenticatedDevice(req);
    if (authRes.status !== 200) {
      return res.status(authRes.status).json({ error: authRes.error });
    }
    const { docRef, data, cleanId } = authRes;
    if (data.ownerId && data.ownerId !== decoded.uid) {
      return res.status(403).json({ error: '이미 다른 Google 계정에 연결된 기기입니다.' });
    }
    await docRef.update({ ownerId: decoded.uid, updatedAt: new Date().toISOString() });
    return res.json({ ok: true, deviceId: cleanId });
  } catch (err) {
    console.error('Admin claim device error:', err);
    return res.status(500).json({ error: '기기 연결 중 오류가 발생했습니다.' });
  }
});

app.get('*', (req, res) => {
  res.sendFile(path.join(__dirname, 'public', 'index.html'));
});

// Malformed / oversized request bodies: answer in JSON instead of Express's default HTML stack trace.
app.use((err, req, res, next) => {
  if (res.headersSent) return next(err);
  const status = err && (err.status || err.statusCode);
  if (status && status >= 400 && status < 500) {
    return res.status(status).json({ error: '잘못된 요청입니다.' });
  }
  console.error('Unhandled error:', err);
  return res.status(500).json({ error: '서버 오류가 발생했습니다.' });
});

const port = Number(process.env.PORT || 8080);
const host = process.env.K_SERVICE ? '0.0.0.0' : '127.0.0.1';
app.listen(port, host, () => {
  console.log(`Server listening on http://localhost:${port}`);
});
