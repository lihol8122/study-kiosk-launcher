'use strict';

const test = require('node:test');
const assert = require('node:assert/strict');
const {
  isValidDeviceId,
  isValidPairingCode,
  isValidPackageName,
  isValidHhmm,
  safeEqual,
  sanitizeApp,
  sanitizeApps,
  sanitizeLocation,
  sanitizeCommand,
  mergeApps,
} = require('../src/validators');
const { redactSensitive } = require('../src/security-middleware');

test('isValidDeviceId accepts valid IDs and rejects invalid ones', () => {
  assert.equal(isValidDeviceId('A1B2'), true);
  assert.equal(isValidDeviceId('TARGET-A1B2'), true);
  assert.equal(isValidDeviceId('ab'), false);
  assert.equal(isValidDeviceId('BAD/ID'), false);
  assert.equal(isValidDeviceId(null), false);
});

test('isValidPairingCode accepts 4..16 alnum and rejects bad inputs', () => {
  assert.equal(isValidPairingCode('XYZ123'), true);
  assert.equal(isValidPairingCode('123'), false);
  assert.equal(isValidPairingCode('ABC_123'), false);
});

test('isValidPackageName and isValidHhmm enforce strict patterns', () => {
  assert.equal(isValidPackageName('com.study.kiosklauncher'), true);
  assert.equal(isValidPackageName('com.bad/<script>'), false);
  assert.equal(isValidHhmm('23:00'), true);
  assert.equal(isValidHhmm('07:30'), true);
  assert.equal(isValidHhmm('24:00'), false);
  assert.equal(isValidHhmm('12:60'), false);
});

test('safeEqual matches identical strings and rejects mismatches', () => {
  assert.equal(safeEqual('ABC123', 'ABC123'), true);
  assert.equal(safeEqual('ABC123', 'ABC124'), false);
  assert.equal(safeEqual('', 'A'), false);
});

test('sanitizeApp clamps numeric fields and normalizes labels', () => {
  const res = sanitizeApp({
    packageName: 'com.example.dict',
    label: '  영어사전  ',
    allowed: 1,
    sessionLimitMin: 9999,
    dailyLimitMin: -5,
    bgAudio: true,
    remainingSec: 100000,
    usedSec: -10,
  });
  assert.deepEqual(res, {
    packageName: 'com.example.dict',
    label: '영어사전',
    allowed: true,
    sessionLimitMin: 1440,
    dailyLimitMin: 0,
    bgAudio: true,
    remainingSec: 86400,
    usedSec: 0,
  });
  assert.equal(sanitizeApp({ packageName: '../evil' }), null);
});

test('sanitizeApps deduplicates and caps at 250', () => {
  const list = [];
  for (let i = 0; i < 300; i++) {
    list.push({ packageName: `com.app.p${i}`, label: `App ${i}` });
  }
  list.push({ packageName: 'com.app.p0', label: 'Duplicate' });
  const res = sanitizeApps(list);
  assert.equal(res.length, 250);
  assert.equal(res[0].label, 'App 0');
});

test('sanitizeLocation validates bounds and rounds coordinates', () => {
  const loc = sanitizeLocation({ lat: 37.56651234, lng: 126.97801234, accuracy: 12.6 }, '2026-12-31T00:00:00Z');
  assert.deepEqual(loc, {
    lat: 37.566512,
    lng: 126.978012,
    accuracy: 13,
    updatedAt: '2026-12-31T00:00:00Z',
  });
  assert.equal(sanitizeLocation({ lat: 95, lng: 126 }, '2026-12-31T00:00:00Z'), null);
});

test('sanitizeCommand allowlists only valid remote commands', () => {
  assert.equal(sanitizeCommand('home'), 'home');
  assert.equal(sanitizeCommand('locate'), 'locate');
  assert.equal(sanitizeCommand('extend:com.example.dict:10'), 'extend:com.example.dict:10');
  assert.equal(sanitizeCommand('reset:com.example.dict'), 'reset:com.example.dict');
  assert.equal(sanitizeCommand('toast:공부 끝!'), 'toast:공부 끝!');
  assert.equal(sanitizeCommand('setpin:2580'), 'setpin:2580');

  assert.equal(sanitizeCommand('extend:com.example.dict:0'), null);
  assert.equal(sanitizeCommand('extend:com.example.dict:9999'), null);
  assert.equal(sanitizeCommand('setpin:12'), null);
  assert.equal(sanitizeCommand('setpin:abcd'), null);
  assert.equal(sanitizeCommand('exec:rm -rf /'), null);
  assert.equal(sanitizeCommand(''), null);
});

test('mergeApps preserves server policy unless pushLocal is true', () => {
  const existing = [
    { packageName: 'com.a', label: 'A', allowed: true, sessionLimitMin: 30, dailyLimitMin: 60, bgAudio: true, remainingSec: 100, usedSec: 50 },
  ];
  const incoming = [
    { packageName: 'com.a', label: 'A-New', allowed: false, sessionLimitMin: 5, dailyLimitMin: 10, bgAudio: false, remainingSec: 500, usedSec: 200 },
  ];

  const serverWins = mergeApps(existing, incoming, false);
  assert.equal(serverWins[0].allowed, true);
  assert.equal(serverWins[0].sessionLimitMin, 30);
  assert.equal(serverWins[0].dailyLimitMin, 60);
  assert.equal(serverWins[0].bgAudio, true);
  assert.equal(serverWins[0].usedSec, 200);
  assert.equal(serverWins[0].remainingSec, 500);

  const localWins = mergeApps(existing, incoming, true);
  assert.equal(localWins[0].allowed, false);
  assert.equal(localWins[0].sessionLimitMin, 5);
  assert.equal(localWins[0].dailyLimitMin, 10);
});

test('redactSensitive masks secrets in nested objects and commands', () => {
  const out = redactSensitive({
    deviceId: 'A1B2',
    pairingCode: 'XYZ123',
    pin: '2580',
    command: 'setpin:2580',
    headers: { authorization: 'Bearer secret-jwt-token' },
  });
  assert.equal(out.deviceId, 'A1B2');
  assert.equal(out.pairingCode, '[REDACTED]');
  assert.equal(out.pin, '[REDACTED]');
  assert.equal(out.command, 'setpin:[REDACTED]');
  assert.equal(out.headers.authorization, '[REDACTED]');
});
