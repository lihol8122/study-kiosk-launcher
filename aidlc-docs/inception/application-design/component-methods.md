# 컴포넌트 메서드 시그니처 (Component Methods)

## `admin-web`
- `validators.js`:
  - `isValidDeviceId(value: unknown): boolean`
  - `isValidPairingCode(value: unknown): boolean`
  - `isValidPackageName(value: unknown): boolean`
  - `isValidHhmm(value: unknown): boolean`
  - `sanitizeString(value: unknown, maxLen: number): string`
  - `sanitizeApp(raw: unknown): SanitizedApp | null`
  - `sanitizeApps(rawList: unknown): SanitizedApp[]`
  - `sanitizeLocation(raw: unknown): SanitizedLocation | null`
  - `sanitizeCommand(raw: unknown): string | null`
  - `mergeApps(existingApps: SanitizedApp[], incomingApps: SanitizedApp[], pushLocal: boolean): SanitizedApp[]`
  - `safeEqual(a: string, b: string): boolean`
- `rate-limiter.js`:
  - `checkAndRecordAuthFailure(key: string, nowMs?: number): Promise<{ allowed: boolean, count: number, retryAfterSec: number }>`
  - `resetAuthFailures(key: string): Promise<void>`
  - `isAuthLocked(key: string, nowMs?: number): Promise<{ locked: boolean, retryAfterSec: number }>`
  - `checkAndRecordCreate(ip: string, nowMs?: number): Promise<{ allowed: boolean, count: number, retryAfterSec: number }>`
- `security-middleware.js`:
  - `createLogger(sink?: (line: string) => void): StructuredLogger`
  - `redactSensitive(obj: unknown): unknown`
  - `securityHeadersMiddleware(req, res, next): void`
  - `requestContextMiddleware(logger): ExpressMiddleware`
  - `errorHandlerMiddleware(logger): ExpressErrorMiddleware`
- `app.js`:
  - `createApp({ db, auth, rateLimiter, config, logger, nowFn }): ExpressApp`

## `app` (Java 8)
- `PinHasher`:
  - `static String hashPin(String pin)` → `"pbkdf2_sha256$100000$<saltHex>$<hashHex>"`
  - `static String hashPinWithSalt(String pin, byte[] salt, int iterations)`
  - `static String legacySha256(String pin)`
  - `static VerifyResult verifyPin(String inputPin, String storedHash)` (`valid`, `needsUpgrade`)
  - `static boolean isPbkdf2Hash(String storedHash)`
- `TimePolicyCalculator`:
  - `static long computeEffectiveLaunchMs(int sessionLimitMin, int dailyLimitMin, long usedTodayMs)`
  - `static long computeRemainingDailyMs(int dailyLimitMin, long usedTodayMs)`
  - `static boolean isInBedtimeWindow(boolean enabled, String startHhmm, String endHhmm, int currentMinuteOfDay)`
  - `static int parseHhmmToMinutes(String hhmm)` (`-1` if invalid)
  - `static long computeSyncBackoffMs(int consecutiveFailures)` (20,000 ms ~ 300,000 ms)
  - `static boolean isAllowedServerUrl(String url)` (`https://` only)
- `RemoteCommandParser`:
  - `static ParsedCommand parse(String rawCommand)` (`type`, `packageName`, `minutes`, `message`, `pin`, `valid`)
- `KioskLogger`:
  - `static String redact(String message)`
  - `static void w(String tag, String method, String message, Throwable t)`
  - `static void e(String tag, String method, String message, Throwable t)`

## `admin-app` (Java 8)
- `AdminInputValidator`:
  - `static boolean isValidDeviceId(String value)`
  - `static boolean isValidPairingCode(String value)`
  - `static boolean isValidHttpsUrl(String value)`
  - `static boolean isValidHhmm(String value)`
  - `static boolean isValidPin(String value)`
  - `static String normalizeServerUrl(String value)`
- `AdminApiClient`:
  - `DeviceResponse fetchDevice(String serverUrl, String deviceId, String pairingCode)`
  - `boolean updateDevice(String serverUrl, String deviceId, String pairingCode, JSONObject patch)`
  - `CreateResponse createDevice(String serverUrl, String deviceName)`
