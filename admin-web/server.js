'use strict';

const path = require('path');
const fs = require('fs');
const admin = require('firebase-admin');
const { getFirestore } = require('firebase-admin/firestore');
const { createApp } = require('./src/app');
const { FirestoreRateLimitStore, InMemoryRateLimitStore } = require('./src/rate-limiter');
const { createLogger } = require('./src/security-middleware');

const logger = createLogger();

const firebaseConfig = JSON.parse(
  fs.readFileSync(path.join(__dirname, 'firebase-applet-config.json'), 'utf8')
);

const adminApp = admin.initializeApp({
  projectId: firebaseConfig.projectId,
});

const db = getFirestore(adminApp, firebaseConfig.firestoreDatabaseId);
const auth = admin.auth();

const useDistributedRateLimit = process.env.RATE_LIMIT_STORE === 'memory'
  ? false
  : Boolean(process.env.K_SERVICE || process.env.RATE_LIMIT_STORE === 'firestore');

const rateLimiter = useDistributedRateLimit
  ? new FirestoreRateLimitStore(db)
  : new InMemoryRateLimitStore();

const app = createApp({
  db,
  auth,
  rateLimiter,
  firebaseConfig,
  logger,
  publicDir: path.join(__dirname, 'public'),
});

const port = Number(process.env.PORT || 8080);
const host = process.env.K_SERVICE ? '0.0.0.0' : '127.0.0.1';
const server = app.listen(port, host, () => {
  logger.info('server_started', `Server listening on http://${host}:${port}`, {
    port,
    host,
    rateLimitStore: useDistributedRateLimit ? 'firestore' : 'memory',
  });
});

function shutdown(signal) {
  logger.info('server_shutdown', `Received ${signal}, closing server`, { signal });
  server.close(() => {
    process.exit(0);
  });
  setTimeout(() => process.exit(1), 10000).unref();
}

process.on('SIGTERM', () => shutdown('SIGTERM'));
process.on('SIGINT', () => shutdown('SIGINT'));
