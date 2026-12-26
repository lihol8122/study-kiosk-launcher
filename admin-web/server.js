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

// Serve public static files
app.use(express.static(path.join(__dirname, 'public')));

// Expose public Firebase Web SDK config to the browser client
app.get('/api/config', (req, res) => {
  res.json(firebaseConfig);
});

/**
 * Device sync endpoint called by the Android Study Kiosk Launcher.
 * Authenticates via deviceId + pairingCode.
 * Merges installed app list & remainingMs from the phone, and returns cloud policies.
 */
app.post('/api/device/sync', async (req, res) => {
  try {
    const { deviceId, pairingCode, installedApps, appliedNonce } = req.body || {};
    if (!deviceId || !pairingCode || typeof deviceId !== 'string' || typeof pairingCode !== 'string') {
      return res.status(400).json({ error: 'deviceId와 pairingCode가 필요합니다.' });
    }

    const cleanId = deviceId.trim().toUpperCase();
    const cleanCode = pairingCode.trim().toUpperCase();
    const docRef = db.collection('devices').doc(cleanId);
    const snap = await docRef.get();

    if (!snap.exists) {
      return res.status(404).json({ error: '등록되지 않은 기기 코드입니다.' });
    }

    const data = snap.data() || {};
    if ((data.pairingCode || '').toUpperCase() !== cleanCode) {
      return res.status(403).json({ error: '페어링 코드가 일치하지 않습니다.' });
    }

    const nowIso = new Date().toISOString();
    const updates = { lastSeenAt: nowIso };

    // Merge installed apps list from phone while preserving cloud-configured limits/allowed flags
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
        });
      }
      updates.apps = merged;
    }

    // Clear pendingCommand if the phone confirms it applied the current nonce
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
      commandNonce: currentNonce,
      pendingCommand: activeCommand,
      apps: updates.apps || data.apps || [],
    });
  } catch (err) {
    console.error('Device sync error:', err);
    return res.status(500).json({ error: '서버 동기화 중 오류가 발생했습니다.' });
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
