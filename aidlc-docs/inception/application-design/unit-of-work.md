# Units of Work 정의 (Unit of Work)

## Unit 1: `unit-1-admin-web` (Backend API, Firestore Rules & Web SPA)
- **위치**: `admin-web/`
- **책임**:
  - `src/validators.js`, `src/rate-limiter.js`, `src/security-middleware.js`, `src/app.js` DI 모듈 분리 및 `server.js` 진입점 정리
  - Cloud Run 분산 스로틀링(`FirestoreRateLimitStore` + `InMemoryRateLimitStore`)
  - HTTP 보안 헤더(엄격 CSP, HSTS, `nosniff`, `DENY`, `Referrer-Policy`), JSON 구조화 로깅(민감 필드 마스킹), `/healthz`, `/readyz`
  - `public/index.html` → `index.html`, `styles.css`, `app.js` 분리 (인라인 스크립트/스타일 제거)
  - `firestore.rules`에 `rate_limits/{key}` 서버 전용 차단 규칙 추가 (기존 `devices/{deviceId}` 규칙 호환 유지)
  - Node.js 단위 테스트, API 통합 테스트, Firestore 규칙 정적/정책 검증 테스트, `fast-check` PBT 구축

## Unit 2: `unit-2-app` (학습 런처 Android APK)
- **위치**: `app/`
- **책임**:
  - 순수 Java 8 도메인 모듈 분리: `PinHasher`(PBKDF2-HMAC-SHA256 100,000회 + 16바이트 솔트 + 레거시 SHA-256 자동 마이그레이션), `TimePolicyCalculator`(남은 시간·취침 시간·지수 백오프·HTTPS 검증), `RemoteCommandParser`
  - `KioskLogger` 도입 및 전역 무음 `catch (Exception ignored) {}` 제거
  - `MainActivity.java`(1,567줄)에서 `AdminMenuController`, `RemoteCommandExecutor` 분리
  - `CloudSyncManager` HTTP 타임아웃(8s/10s), `finally` 리소스 해제, 지수 백오프(20s~300s), 서버 URL 외부화(`R.string.default_server_url`) 및 HTTPS 강제
  - `app/test/` JVM 단위 테스트 및 속성 기반 테스트(PBT, seed 재현 + 축소 지원) 구축

## Unit 3: `unit-3-admin-app` (원격 관리자 Android APK)
- **위치**: `admin-app/`
- **책임**:
  - 순수 Java 8 `AdminInputValidator` 분리
  - `MainActivity.java`(783줄)에서 `AdminApiClient`, `AdminPrefsStore`, `AdminDialogs`, `KioskLogger` 분리
  - HTTP 타임아웃(8s/10s), `finally` 해제, HTTPS 강제, 무음 예외 제거, 서버 URL 외부화(`R.string.default_server_url`)
  - `admin-app/test/` JVM 단위 테스트 및 PBT 구축

## Unit 4: `unit-4-deployment-scripts` (빌드 스크립트, CI/CD & 운영 문서)
- **위치**: `build_apk.sh`, `admin-app/build_apk.sh`, `.gitignore`, `.github/workflows/ci.yml`
- **책임**:
  - 서명 키스토어 비밀번호·별칭·SDK 경로·버전·서버 URL 외부화 및 미설정 시 fail-closed (`--dev-debug` 명시 시에만 개발용 임시 키스토어)
  - `.gitignore`에 `signing/signing.env` 등 비밀 파일 패턴 추가
  - GitHub Actions CI 워크플로우(Node.js 단위/통합/PBT + Java 단위/PBT + 보안 취약점 점검) 및 경량 변경 관리/COE 운영 가이드 문서화
