# API 문서 (API Documentation)

## REST API (`admin-web/server.js`)

### 1. Firebase 클라이언트 설정 조회
- **Method**: `GET`
- **Path**: `/api/config`
- **목적**: 웹 대시보드(`public/index.html`) 초기화를 위한 Firebase 웹 설정 JSON을 반환한다.
- **요청**: 없음
- **응답**: `firebase-applet-config.json` 객체 (`apiKey`, `appId`, `authDomain`, `projectId`, `firestoreDatabaseId` 등)

### 2. 학습 기기 주기 동기화
- **Method**: `POST`
- **Path**: `/api/device/sync`
- **목적**: 학습 기기(`app/`)가 20초 주기 및 `onResume` 시 현재 상태·사용량·위치를 보고하고, 서버의 최신 정책과 대기 중인 원격 명령을 수신한다.
- **요청**:
  ```json
  {
    "deviceId": "A1B2",
    "pairingCode": "XYZ123",
    "pushLocal": false,
    "kioskLocked": true,
    "linkBlocked": true,
    "appliedNonce": 3,
    "batteryPct": 85,
    "currentApp": "학습 런처 홈",
    "location": { "lat": 37.5665, "lng": 126.9780, "accuracy": 15, "updatedAt": "2026-12-31T01:00:00Z" },
    "installedApps": [
      {
        "packageName": "com.example.dict",
        "label": "영어사전",
        "allowed": true,
        "sessionLimitMin": 30,
        "dailyLimitMin": 120,
        "bgAudio": false,
        "remainingSec": 3600,
        "usedSec": 1200
      }
    ]
  }
  ```
- **응답**:
  - `200 OK`: `{ ok, localApplied, deviceName, kioskLocked, linkBlocked, bedtimeEnabled, bedtimeStart, bedtimeEnd, commandNonce, pendingCommand, apps[] }`
  - `400` / `403` / `404` / `429` / `500`: `{ error: "..." }`

### 3. 관리자 앱 기기 상태 조회
- **Method**: `POST`
- **Path**: `/api/admin/device`
- **목적**: `admin-app`이 페어링된 학습 기기의 현재 상태, 위치, 정책, 앱 목록을 조회한다.
- **요청**: `{ "deviceId": "A1B2", "pairingCode": "XYZ123" }`
- **응답**:
  - `200 OK`: `{ ok, deviceId, deviceName, kioskLocked, linkBlocked, bedtimeEnabled, bedtimeStart, bedtimeEnd, batteryPct, currentApp, location, lastSeenAt, apps[] }`
  - `400` / `403` / `404` / `429` / `500`: `{ error: "..." }`

### 4. 관리자 앱 정책 수정 및 원격 명령 큐잉
- **Method**: `POST`
- **Path**: `/api/admin/update`
- **목적**: `admin-app`이 변경된 정책 필드만 부분 업데이트하거나 일회성 원격 명령을 등록한다.
- **요청**:
  ```json
  {
    "deviceId": "A1B2",
    "pairingCode": "XYZ123",
    "kioskLocked": true,
    "linkBlocked": true,
    "bedtimeEnabled": true,
    "bedtimeStart": "23:00",
    "bedtimeEnd": "07:00",
    "apps": [],
    "command": "extend:com.example.dict:10"
  }
  ```
  - 지원 `command` 형식: `extend:<pkg>:<min>`, `reset:<pkg>`, `toast:<msg>`, `home`, `locate`, `setpin:<pin>`
- **응답**: `200 OK`: `{ ok: true }` / 오류 시 `{ error: "..." }`

### 5. 관리자 앱 새 기기 발급
- **Method**: `POST`
- **Path**: `/api/admin/create`
- **목적**: Google 로그인 없이 `admin-app`에서 새 기기 ID(4자리)와 페어링 코드(6자리)를 즉시 발급해 Firestore에 생성한다. (IP당 시간당 최대 10회 제한)
- **요청**: `{ "deviceName": "학습 기기" }`
- **응답**: `200 OK`: `{ ok: true, deviceId, pairingCode, deviceName }`

### 6. 웹 대시보드 기존 기기 계정 연결 (Claim)
- **Method**: `POST`
- **Path**: `/api/admin/claim`
- **목적**: `admin-app`에서 발급한 기기(`ownerId == ""`)를 웹 대시보드에 로그인한 Google 계정의 `uid`에 귀속시킨다.
- **요청**:
  - 헤더: `Authorization: Bearer <Firebase ID Token>`
  - 본문: `{ "deviceId": "A1B2", "pairingCode": "XYZ123" }`
- **응답**: `200 OK`: `{ ok: true, deviceId }` / `401` / `403` / `404` / `429`

## 내부 API

### `KioskManager` (`com.study.kiosklauncher.KioskManager`)
- **메서드**:
  - `boolean isDeviceOwner()` / `boolean isInLockTaskMode()`
  - `void enableKioskMode(Activity activity)` / `void disableKioskMode(Activity activity)` / `void disableKioskModeTemporarily(Activity activity)`
  - `void applyLinkBlockingPolicy()` / `void updateLockTaskWhitelist()` / `void forceStopAppIfOwner(String pkg)`
  - `boolean clearDeviceOwner(Activity activity)`
  - `boolean verifyPin(String pin)` / `long getPinLockRemainingMs()` / `void setPin(String newPin)` / `void resetPinToDefault()`
  - `long getEffectiveLaunchMs(String pkg)` / `long getRemainingMs(String pkg)` / `void extendAppTimeMinutes(String pkg, int extraMinutes)` / `void resetAppTimeToday(String pkg)`
  - `void startTimedSession(String pkg)` / `void stopTimedSessionAndDeduct()`
  - `boolean isInBedtimeWindow()` / `void setBedtimeConfig(boolean enabled, String start, String end)`
- **매개변수**: Android `Activity`, 패키지명 `String pkg`, 시간(분/밀리초), PIN 문자열.
- **반환 타입**: 상태 불리언, 남은 시간(`long` ms), 사용량(`int` sec), 허용 패키지 `Set<String>`.

### `CloudSyncManager` (`com.study.kiosklauncher.CloudSyncManager`)
- **메서드**:
  - `void saveCredentials(String serverUrl, String deviceId, String pairingCode)` / `void clearCredentials()`
  - `void markLocalPolicyChanged()`
  - `void requestFreshLocation(Runnable onUpdated)`
  - `void syncNow(List<AppSyncItem> installedApps, String currentAppLabel, boolean includeLocation, KioskManager km, SyncListener listener)`
- **매개변수**: 설치 앱 목록, 현재 실행 앱 라벨, 위치 포함 여부, `KioskManager`, 비동기 콜백 `SyncListener`.
- **반환 타입**: `void` (결과는 `SyncListener.onSyncSuccess` / `onSyncError`로 전달).

### `TimerReceiver` & `TimerOverlayService`
- **메서드**:
  - `TimerReceiver.scheduleTimers(Context context, String pkg, String label, long remainingMs)` / `cancelTimers(Context context)`
  - `TimerOverlayService.start(Context context, String label, long durationMs)` / `stop(Context context)`
- **매개변수**: `Context`, 대상 패키지명/라벨, 남은 시간(ms).
- **반환 타입**: `void`.

### Android ADB Broadcast 인터페이스 (`PinResetReceiver`)
- **Action**: `com.study.kiosklauncher.ACTION_RESET_PIN` (`android.permission.DUMP` 권한 보호)
- **Extra**: `pin` (선택, 4자 이상이면 해당 PIN으로 변경, 미지정 시 `1234`로 리셋)

## 데이터 모델

### `DevicePolicy` (Firestore `/devices/{deviceId}`)
- **필드**:
  - `ownerId` (string, `<= 128`, 불변 — APK 발급 시 빈 문자열 `""`, 웹 Claim 시 Firebase Auth UID)
  - `deviceName` (string, 1..80)
  - `pairingCode` (string, 4..16, `^[A-Z0-9]+$`, 불변)
  - `kioskLocked` (boolean, 필수)
  - `linkBlocked` (boolean, 필수)
  - `bedtimeEnabled` (boolean, 선택)
  - `bedtimeStart`, `bedtimeEnd` (string, `HH:MM`, `<= 8`)
  - `batteryPct` (number, `-1..100`)
  - `currentApp` (string, `<= 80`)
  - `location` (map: `lat` `-90..90`, `lng` `-180..180`, `accuracy` `0..100000`, `updatedAt` ISO string)
  - `commandNonce` (number, `>= 0`), `pendingCommand` (string, `<= 200`)
  - `apps` (list, 최대 250개: `{ packageName, label, allowed, sessionLimitMin, dailyLimitMin, bgAudio, remainingSec, usedSec }`)
  - `lastSeenAt`, `updatedAt` (ISO 8601 string, `<= 64`)
- **관계**: 사용자(`ownerId`) 1 : N 기기(`devices/{deviceId}`), 기기 1 : N `apps` 내장 배열.
- **검증**: `admin-web/firestore.rules` 및 `admin-web/server.js`(`DEVICE_ID_RE`, `PAIRING_CODE_RE`, `PACKAGE_NAME_RE`, `HHMM_RE`, `sanitizeApp`)에서 이중 검증.
