'use strict';

const crypto = require('crypto');

const SENSITIVE_KEY_RE = /^(pairingcode|pin|password|authorization|token|idtoken|secret|apikey)$/i;
const SENSITIVE_CMD_RE = /^setpin:.+$/i;

function redactSensitive(value, depth = 0) {
  if (depth > 8 || value === null || value === undefined) return value;
  if (typeof value === 'string') {
    if (SENSITIVE_CMD_RE.test(value.trim())) return 'setpin:[REDACTED]';
    if (/^Bearer\s+\S+/i.test(value)) return 'Bearer [REDACTED]';
    return value;
  }
  if (Array.isArray(value)) {
    return value.map((item) => redactSensitive(item, depth + 1));
  }
  if (typeof value === 'object') {
    const out = {};
    for (const [k, v] of Object.entries(value)) {
      if (SENSITIVE_KEY_RE.test(k)) {
        out[k] = '[REDACTED]';
      } else {
        out[k] = redactSensitive(v, depth + 1);
      }
    }
    return out;
  }
  return value;
}

function createLogger(sink = (line) => process.stdout.write(line + '\n')) {
  function emit(level, event, message, meta = {}) {
    const entry = {
      timestamp: new Date().toISOString(),
      level,
      event,
      message: typeof message === 'string' ? redactSensitive(message) : String(message),
      ...redactSensitive(meta),
    };
    sink(JSON.stringify(entry));
  }

  return {
    info: (event, message, meta) => emit('INFO', event, message, meta),
    warn: (event, message, meta) => emit('WARN', event, message, meta),
    error: (event, message, meta) => emit('ERROR', event, message, meta),
  };
}

const CSP_POLICY = [
  "default-src 'self'",
  "script-src 'self' https://www.gstatic.com",
  "style-src 'self'",
  "img-src 'self' data: https:",
  "connect-src 'self' https://*.googleapis.com https://*.firebaseio.com https://*.firebaseapp.com https://identitytoolkit.googleapis.com https://securetoken.googleapis.com",
  "frame-src https://www.openstreetmap.org https://*.firebaseapp.com https://accounts.google.com",
  "base-uri 'self'",
  "object-src 'none'",
  "frame-ancestors 'none'",
].join('; ');

function securityHeadersMiddleware(req, res, next) {
  res.setHeader('Content-Security-Policy', CSP_POLICY);
  res.setHeader('Strict-Transport-Security', 'max-age=31536000; includeSubDomains');
  res.setHeader('X-Content-Type-Options', 'nosniff');
  res.setHeader('X-Frame-Options', 'DENY');
  res.setHeader('Referrer-Policy', 'strict-origin-when-cross-origin');
  next();
}

function requestContextMiddleware(logger) {
  return (req, res, next) => {
    const incomingId = typeof req.headers['x-request-id'] === 'string'
      ? req.headers['x-request-id'].trim().slice(0, 64)
      : '';
    const requestId = incomingId || crypto.randomUUID();
    req.requestId = requestId;
    res.setHeader('X-Request-Id', requestId);

    const startMs = Date.now();
    res.on('finish', () => {
      if (req.path === '/healthz') return;
      logger.info('http_request', `${req.method} ${req.path} ${res.statusCode}`, {
        requestId,
        method: req.method,
        path: req.path,
        statusCode: res.statusCode,
        durationMs: Date.now() - startMs,
        ip: req.ip || 'unknown',
      });
    });
    next();
  };
}

function errorHandlerMiddleware(logger) {
  return (err, req, res, next) => {
    if (res.headersSent) return next(err);
    const requestId = req.requestId || crypto.randomUUID();
    const status = err && (err.status || err.statusCode);
    if (status === 413) {
      logger.warn('payload_too_large', 'Request entity too large', { requestId, path: req.path });
      return res.status(413).json({ error: '요청 본문이 허용 크기(256KB)를 초과했습니다.', requestId });
    }
    if (status && status >= 400 && status < 500) {
      logger.warn('client_error', 'Malformed client request', { requestId, path: req.path, status });
      return res.status(status).json({ error: '잘못된 요청입니다.', requestId });
    }
    logger.error('unhandled_error', 'Unhandled server error', {
      requestId,
      path: req.path,
      errorName: err && err.name ? err.name : 'Error',
    });
    return res.status(500).json({ error: 'Internal server error', requestId });
  };
}

module.exports = {
  CSP_POLICY,
  redactSensitive,
  createLogger,
  securityHeadersMiddleware,
  requestContextMiddleware,
  errorHandlerMiddleware,
};
