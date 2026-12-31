'use strict';

const crypto = require('crypto');

const DEVICE_ID_RE = /^[A-Z0-9-]{4,32}$/;
const PAIRING_CODE_RE = /^[A-Z0-9]{4,16}$/;
const PACKAGE_NAME_RE = /^[A-Za-z0-9._]{1,255}$/;
const HHMM_RE = /^([01]?\d|2[0-3]):[0-5]\d$/;
const PIN_RE = /^[0-9]{4,16}$/;
const MAX_APPS = 250;
const MAX_COMMAND_LEN = 200;

function isValidDeviceId(value) {
  return typeof value === 'string' && DEVICE_ID_RE.test(value.trim().toUpperCase());
}

function isValidPairingCode(value) {
  return typeof value === 'string' && PAIRING_CODE_RE.test(value.trim().toUpperCase());
}

function isValidPackageName(value) {
  return typeof value === 'string' && PACKAGE_NAME_RE.test(value);
}

function isValidHhmm(value) {
  return typeof value === 'string' && HHMM_RE.test(value.trim());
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

function sanitizeString(value, maxLen) {
  if (typeof value !== 'string') return '';
  return value.trim().slice(0, maxLen);
}

/** Normalises one app entry so nothing malformed reaches Firestore / the dashboard. */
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

function sanitizeApps(rawList) {
  if (!Array.isArray(rawList)) return [];
  const cleanApps = [];
  const seen = new Set();
  for (const rawApp of rawList) {
    if (cleanApps.length >= MAX_APPS) break;
    const clean = sanitizeApp(rawApp);
    if (!clean || seen.has(clean.packageName)) continue;
    seen.add(clean.packageName);
    cleanApps.push(clean);
  }
  return cleanApps;
}

function sanitizeLocation(raw, fallbackIso) {
  if (!raw || typeof raw !== 'object') return null;
  if (typeof raw.lat !== 'number' || !Number.isFinite(raw.lat) || raw.lat < -90 || raw.lat > 90) return null;
  if (typeof raw.lng !== 'number' || !Number.isFinite(raw.lng) || raw.lng < -180 || raw.lng > 180) return null;
  const acc = (typeof raw.accuracy === 'number' && Number.isFinite(raw.accuracy) && raw.accuracy >= 0 && raw.accuracy <= 100000)
    ? Math.round(raw.accuracy)
    : 0;
  return {
    lat: Number(raw.lat.toFixed(6)),
    lng: Number(raw.lng.toFixed(6)),
    accuracy: acc,
    updatedAt: typeof raw.updatedAt === 'string' && raw.updatedAt.trim()
      ? raw.updatedAt.trim().slice(0, 64)
      : fallbackIso,
  };
}

/** Validates remote command against allowlisted verbs & formats. */
function sanitizeCommand(raw) {
  if (typeof raw !== 'string') return null;
  const clean = raw.trim();
  if (!clean || clean.length > MAX_COMMAND_LEN) return null;

  if (clean === 'home' || clean === 'locate') return clean;

  if (clean.startsWith('toast:')) {
    const msg = clean.slice('toast:'.length).trim();
    if (!msg || msg.length > 180) return null;
    return 'toast:' + msg;
  }

  if (clean.startsWith('reset:')) {
    const pkg = clean.slice('reset:'.length).trim();
    if (!PACKAGE_NAME_RE.test(pkg)) return null;
    return 'reset:' + pkg;
  }

  if (clean.startsWith('extend:')) {
    const parts = clean.split(':');
    if (parts.length !== 3) return null;
    const pkg = parts[1];
    const min = Number(parts[2]);
    if (!PACKAGE_NAME_RE.test(pkg)) return null;
    if (!Number.isInteger(min) || min < 1 || min > 1440) return null;
    return `extend:${pkg}:${min}`;
  }

  if (clean.startsWith('setpin:')) {
    const pin = clean.slice('setpin:'.length).trim();
    if (!PIN_RE.test(pin)) return null;
    return 'setpin:' + pin;
  }

  return null;
}

/**
 * Merges incoming device app list with server policy.
 * Policy fields come from the server copy unless pushLocal === true;
 * usage counters (remainingSec / usedSec) and label always come from the phone.
 */
function mergeApps(existingApps, incomingApps, pushLocal) {
  if (!Array.isArray(incomingApps)) return [];
  const existingByPkg = new Map();
  if (Array.isArray(existingApps)) {
    for (const item of existingApps) {
      if (item && typeof item.packageName === 'string' && item.packageName) {
        const cleanExisting = sanitizeApp(item);
        if (cleanExisting) existingByPkg.set(cleanExisting.packageName, cleanExisting);
      }
    }
  }

  const merged = [];
  const seen = new Set();
  for (const rawApp of incomingApps) {
    if (merged.length >= MAX_APPS) break;
    const phoneApp = sanitizeApp(rawApp);
    if (!phoneApp || seen.has(phoneApp.packageName)) continue;
    seen.add(phoneApp.packageName);
    const prev = pushLocal ? null : existingByPkg.get(phoneApp.packageName) || null;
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
  return merged;
}

function randCode(len) {
  const chars = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789';
  let out = '';
  for (let i = 0; i < len; i++) {
    out += chars[crypto.randomInt(chars.length)];
  }
  return out;
}

module.exports = {
  DEVICE_ID_RE,
  PAIRING_CODE_RE,
  PACKAGE_NAME_RE,
  HHMM_RE,
  PIN_RE,
  MAX_APPS,
  MAX_COMMAND_LEN,
  isValidDeviceId,
  isValidPairingCode,
  isValidPackageName,
  isValidHhmm,
  safeEqual,
  clampInt,
  sanitizeString,
  sanitizeApp,
  sanitizeApps,
  sanitizeLocation,
  sanitizeCommand,
  mergeApps,
  randCode,
};
