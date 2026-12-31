# 컴포넌트 의존성 (Component Dependencies)

## 의존성 매트릭스 (비순환 DAG)

| 컴포넌트 | 의존 대상 | 통신 패턴 | 순환 여부 |
|---|---|---|---|
| `admin-web/src/validators.js` | Node `crypto` (표준 라이브러리) | 동기 순수 함수 호출 | 없음 |
| `admin-web/src/rate-limiter.js` | Firestore 인터페이스 (DI) | 비동기 Promise / 트랜잭션 | 없음 |
| `admin-web/src/security-middleware.js` | Node `crypto` | Express 미들웨어 체인 | 없음 |
| `admin-web/src/app.js` | `validators`, `rate-limiter`, `security-middleware`, DI `db`/`auth` | Express 라우팅 | 없음 |
| `admin-web/server.js` | `src/app.js`, `firebase-admin` | 진입점 조립 | 없음 |
| `admin-web/public/app.js` | `/api/config`, `/api/admin/claim`, Firebase Web SDK | HTTPS JSON / Firestore onSnapshot | 없음 |
| `app` 순수 Java (`PinHasher`, `TimePolicyCalculator`, `RemoteCommandParser`) | JDK 8 표준 라이브러리만 | 동기 정적 메서드 | 없음 |
| `app` Android (`KioskManager`, `CloudSyncManager`, `AdminMenuController`, `RemoteCommandExecutor`, `MainActivity`) | `app` 순수 Java, `KioskLogger`, Android SDK, `admin-web` API | 메서드 호출 / HTTPS JSON | 없음 |
| `admin-app` 순수 Java (`AdminInputValidator`) | JDK 8 표준 라이브러리만 | 동기 정적 메서드 | 없음 |
| `admin-app` Android (`AdminApiClient`, `AdminPrefsStore`, `AdminDialogs`, `MainActivity`) | `AdminInputValidator`, `KioskLogger`, Android SDK, `admin-web` API | 메서드 호출 / HTTPS JSON | 없음 |
| `deployment-scripts` | `app`, `admin-app`, `admin-web` | CLI 빌드 · CI 실행 | 없음 |

## Mermaid 의존성 도식
```mermaid
flowchart LR
    V["admin-web/validators"] --> AppJS["admin-web/src/app"]
    RL["admin-web/rate-limiter"] --> AppJS
    SM["admin-web/security-middleware"] --> AppJS
    AppJS --> Server["admin-web/server"]
    AppPure["app 순수 Java<br/>PinHasher / TimePolicy / CommandParser"] --> AppAndroid["app Android<br/>MainActivity / KioskManager / CloudSync"]
    AdminPure["admin-app 순수 Java<br/>AdminInputValidator"] --> AdminAndroid["admin-app Android<br/>MainActivity / AdminApiClient"]
    AppAndroid -->|"HTTPS /api/device/sync"| Server
    AdminAndroid -->|"HTTPS /api/admin/*"| Server
    Scripts["deployment-scripts / CI"] -.->|"빌드 / 테스트"| Server
    Scripts -.->|"CLI APK 빌드"| AppAndroid
    Scripts -.->|"CLI APK 빌드"| AdminAndroid
```

### 텍스트 대안
```text
admin-web: validators, rate-limiter, security-middleware -> src/app -> server
app: (PinHasher, TimePolicyCalculator, RemoteCommandParser) -> (KioskManager, CloudSyncManager, AdminMenuController, RemoteCommandExecutor, MainActivity) -> HTTPS -> admin-web/server
admin-app: (AdminInputValidator) -> (AdminApiClient, AdminPrefsStore, AdminDialogs, MainActivity) -> HTTPS -> admin-web/server
deployment-scripts: builds/tests app, admin-app, admin-web (acyclic DAG)
```
