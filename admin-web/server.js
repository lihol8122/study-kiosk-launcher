const express = require('express');
const path = require('path');
const fs = require('fs');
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
app.use(express.json({ limit: '1mb' }));
app.use(express.static(path.join(__dirname, 'public')));

app.get('/api/config', (req, res) => {
  res.json(firebaseConfig);
});

async function loadAuthenticatedDevice(deviceId, pairingCode) {
  if (!deviceId || !pairingCode || typeof deviceId !== 'string' || typeof pairingCode !== 'string') {
    return { status: 400, error: 'deviceId와 pairingCode가 필요합니다.' };
  }
  let cleanId = deviceId.trim().toUpperCase();
  const cleanCode = pairingCode.trim().toUpperCase();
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
    return { status: 404, error: '등록되지 않은 기기 ID입니다.' };
  }
  const data = snap.data() || {};
  if ((data.pairingCode || '').toUpperCase() !== cleanCode) {
    return { status: 403, error: '페어링 코드가 일치하지 않습니다.' };
  }
  return { status: 200, docRef, data, cleanId };
}

/**
 * Called by the managed Study Kiosk launcher every ~20s and on resume.
 */
app.post('/api/device/sync', async (req, res) => {
  try {
    const { deviceId, pairingCode, installedApps, appliedNonce, batteryPct, currentApp, location } = req.body || {};
    const authRes = await loadAuthenticatedDevice(deviceId, pairingCode);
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
      for (const phoneApp of installedApps) {
        if (!phoneApp || !phoneApp.packageName) continue;
        const prev = existingByPkg.get(phoneApp.packageName);
        merged.push({
          packageName: String(phoneApp.packageName),
          label: String(phoneApp.label || phoneApp.packageName),
          allowed: prev ? Boolean(prev.allowed) : Boolean(phoneApp.allowed),
          sessionLimitMin: prev ? Number(prev.sessionLimitMin || 0) : Number(phoneApp.sessionLimitMin || 0),
          dailyLimitMin: prev ? Number(prev.dailyLimitMin || 0) : Number(phoneApp.dailyLimitMin || 0),
          bgAudio: prev ? Boolean(prev.bgAudio) : Boolean(phoneApp.bgAudio),
          remainingSec: typeof phoneApp.remainingSec === 'number' ? phoneApp.remainingSec : (prev ? prev.remainingSec : -1),
          usedSec: typeof phoneApp.usedSec === 'number' ? phoneApp.usedSec : (prev ? Number(prev.usedSec || 0) : 0),
        });
      }
      updates.apps = merged;
    }

    let activeCommand = data.pendingCommand || '';
    const currentNonce = Number(data.commandNonce || 0);
    if (typeof appliedNonce === 'number' && appliedNonce >= currentNonce && activeCommand) {
      updates.pendingCommand = '';
      activeCommand = '';
    }

    await docRef.update(updates);

    return res.json({
      ok: true,
      deviceName: data.deviceName || cleanId,
      kioskLocked: data.kioskLocked !== false,
      linkBlocked: data.linkBlocked !== false,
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
    const { deviceId, pairingCode } = req.body || {};
    const authRes = await loadAuthenticatedDevice(deviceId, pairingCode);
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
      deviceId, pairingCode,
      kioskLocked, linkBlocked,
      bedtimeEnabled, bedtimeStart, bedtimeEnd,
      apps, command,
    } = req.body || {};
    const authRes = await loadAuthenticatedDevice(deviceId, pairingCode);
    if (authRes.status !== 200) {
      return res.status(authRes.status).json({ error: authRes.error });
    }
    const { docRef, data } = authRes;

    const updates = { updatedAt: new Date().toISOString() };
    if (typeof kioskLocked === 'boolean') updates.kioskLocked = kioskLocked;
    if (typeof linkBlocked === 'boolean') updates.linkBlocked = linkBlocked;
    if (typeof bedtimeEnabled === 'boolean') updates.bedtimeEnabled = bedtimeEnabled;
    if (typeof bedtimeStart === 'string' && bedtimeStart.length <= 8) updates.bedtimeStart = bedtimeStart;
    if (typeof bedtimeEnd === 'string' && bedtimeEnd.length <= 8) updates.bedtimeEnd = bedtimeEnd;
    if (Array.isArray(apps)) updates.apps = apps;

    if (typeof command === 'string' && command.trim().length > 0 && command.length <= 200) {
      updates.pendingCommand = command.trim();
      updates.commandNonce = Number(data.commandNonce || 0) + 1;
    }

    await docRef.update(updates);
    return res.json({ ok: true });
  } catch (err) {
    console.error('Admin update error:', err);
    return res.status(500).json({ error: '설정 저장 중 오류가 발생했습니다.' });
  }
});

const crypto = require('crypto');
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
app.post('/api/admin/create', async (req, res) => {
  try {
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
    const decoded = await admin.auth().verifyIdToken(token);
    const { deviceId, pairingCode } = req.body || {};
    const authRes = await loadAuthenticatedDevice(deviceId, pairingCode);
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

const port = Number(process.env.PORT || 8080);
const host = process.env.K_SERVICE ? '0.0.0.0' : '127.0.0.1';
app.listen(port, host, () => {
  console.log(`Server listening on http://localhost:${port}`);
});
