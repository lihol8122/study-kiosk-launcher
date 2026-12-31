# 컴포넌트 정의 (Components)

## 1. `admin-web` 컴포넌트 (`US-02`, `US-03`, `US-04`, `US-09`)
- **ValidatorsModule (`admin-web/src/validators.js`)**: `deviceId`, `pairingCode`, `packageName`, `HH:MM`, `command`, `location`, `apps` 배열 입력 검증·정제(`sanitizeApp`, `sanitizeCommand`, `mergeApps`) 순수 함수 담당.
- **RateLimiterModule (`admin-web/src/rate-limiter.js`)**: `RateLimitStore` 인터페이스와 `InMemoryRateLimitStore`, `FirestoreRateLimitStore`(`rate_limits/{key}` 트랜잭션 기반) 구현.
- **SecurityMiddlewareModule (`admin-web/src/security-middleware.js`)**: HTTP 보안 헤더(CSP, HSTS, `nosniff`, `DENY`, `Referrer-Policy`), `requestId` 부여, 민감 필드 마스킹 JSON 구조화 로거, 전역 오류 처리기(fail-closed).
- **AdminWebAppFactory (`admin-web/src/app.js` + `admin-web/server.js`)**: DI 기반 Express 앱 팩토리(`/api/config`, `/healthz`, `/readyz`, `/api/device/sync`, `/api/admin/*`) 및 서버 진입점/Graceful Shutdown.
- **AdminWebSpa (`admin-web/public/index.html`, `styles.css`, `app.js`)**: 인라인 스크립트/스타일 없는 정적 웹 대시보드.
- **FirestoreRules (`admin-web/firestore.rules`)**: `devices/{deviceId}` 기존 스키마 호환 보안 규칙 + `rate_limits/{key}` 클라이언트 전면 차단 규칙.

## 2. `app` 컴포넌트 (`US-01`, `US-05`, `US-06`, `US-07`)
- **PinHasher (`app/.../PinHasher.java`, 순수 Java)**: 16바이트 `SecureRandom` 솔트 + `PBKDF2WithHmacSHA256`(100,000회) 해싱, 레거시 무솔트 SHA-256 호환 검증 및 마이그레이션 판정, 상수 시간 비교.
- **TimePolicyCalculator (`app/.../TimePolicyCalculator.java`, 순수 Java)**: 1회/일일 제한 남은 시간 계산, 자정 넘김 포함 취침 시간대(`HH:MM`) 판정, 동기화 지수 백오프 계산, HTTPS URL 검증.
- **RemoteCommandParser (`app/.../RemoteCommandParser.java`, 순수 Java)**: 원격 명령(`extend`, `reset`, `toast`, `home`, `locate`, `setpin`) 파싱·정규화·검증.
- **KioskLogger (`app/.../KioskLogger.java`)**: 민감 데이터(PIN, 페어링 코드) 마스킹 포함 구조화 `android.util.Log` 래퍼.
- **KioskManager (`app/.../KioskManager.java`)**: DevicePolicyManager, LockTask, 링크차단, SharedPreferences, `PinHasher`·`TimePolicyCalculator` 위임.
- **CloudSyncManager (`app/.../CloudSyncManager.java`)**: `/api/device/sync` HTTPS 클라이언트(연결 8s/읽기 10s 타임아웃, `finally` 해제, 지수 백오프, 외부화 기본 URL).
- **AdminMenuController (`app/.../AdminMenuController.java`)**: `MainActivity`에서 분리된 PIN 다이얼로그·로컬 관리자 설정 메뉴·앱 시간 설정 UI.
- **RemoteCommandExecutor (`app/.../RemoteCommandExecutor.java`)**: `MainActivity`에서 분리된 원격 명령 실행 및 원격 알림 오버레이 처리.
- **MainActivity (`app/.../MainActivity.java`)**: 홈 앱 그리드 UI, 드래그 정렬, 테마, 생명주기 및 컨트롤러 조율.

## 3. `admin-app` 컴포넌트 (`US-05`, `US-06`, `US-08`)
- **AdminInputValidator (`admin-app/.../AdminInputValidator.java`, 순수 Java)**: `deviceId`, `pairingCode`, HTTPS `serverUrl`, `HH:MM`, `pin`, `command` 입력 검증.
- **AdminApiClient (`admin-app/.../AdminApiClient.java`)**: `/api/admin/create`, `/api/admin/device`, `/api/admin/update` HTTPS 통신(8s/10s 타임아웃, `finally` 해제, JSON 직렬화/파싱).
- **AdminPrefsStore (`admin-app/.../AdminPrefsStore.java`)**: `SharedPreferences` 기기 목록·인증정보 영속화.
- **AdminDialogs (`admin-app/.../AdminDialogs.java`)**: 기기 추가/페어링, 앱 시간 제한, 취침 설정, 원격 알림/PIN 변경 다이얼로그.
- **KioskLogger (`admin-app/.../KioskLogger.java`)**: 민감 데이터 마스킹 포함 구조화 로거.
- **MainActivity (`admin-app/.../MainActivity.java`)**: 화면 렌더링 및 모듈 조율.

## 4. `deployment-scripts` 컴포넌트 (`US-05`)
- **ApkBuildScripts (`build_apk.sh`, `admin-app/build_apk.sh`)**: 환경변수/`signing/signing.env` 기반 서명 정보·SDK 경로·버전·서버 URL 주입, 미설정 시 fail-closed(`--dev-debug` 명시 시에만 개발용 임시 키스토어 허용).
- **CiWorkflow (`.github/workflows/ci.yml`)**: Node.js 단위/통합/PBT + Java 순수 로직 단위/PBT + 보안 취약점 점검(`npm audit`) 자동화.
