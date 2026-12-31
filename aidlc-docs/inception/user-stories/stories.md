# 사용자 스토리 (User Stories)

## FR ↔ User Story 매핑표

| FR ID | User Story ID | 주 페르소나 | 대상 컴포넌트 |
|---|---|---|---|
| FR-01 | US-01 | P-02, P-01 | `app/` |
| FR-02 | US-02 | P-02, P-03 | `admin-web/` |
| FR-03 | US-03 | P-02, P-03 | `admin-web/` |
| FR-04 | US-04 | P-03 | `admin-web/` |
| FR-05 | US-05 | P-03 | `deployment-scripts`, `app/`, `admin-app/` |
| FR-06 | US-06 | P-01, P-03 | `app/`, `admin-app/` |
| FR-07 | US-07 | P-01, P-03 | `app/` |
| FR-08 | US-08 | P-02, P-03 | `admin-app/` |
| FR-09 | US-09 | P-02, P-03 | `admin-web/` |

---

## US-01: 적응형 솔트 해시 PIN 보호 및 무중단 마이그레이션 (`FR-01`)
- **As a** 보호자/원격 관리자(`P-02`) 및 학습자(`P-01`),
- **I want** 학습 기기의 관리자 PIN이 16바이트 랜덤 솔트 기반 `PBKDF2WithHmacSHA256`(100,000회)으로 저장되고 기존 레거시 해시 PIN도 재설정 없이 자동 마이그레이션되기를 원한다,
- **So that** 기기 저장소가 노출되더라도 오프라인 PIN 추측 공격을 방어하면서 기존 기기 업그레이드 시 관리자가 잠기지 않는다.
- **인수 조건 (Acceptance Criteria)**:
  - **AC-01-1**: Given 신규 PIN이 설정될 때, When `PinHasher.hashPin(pin)`을 호출하면, Then 16바이트 랜덤 솔트와 `PBKDF2WithHmacSHA256`(100,000회, 256비트)으로 해시된 포맷(`pbkdf2_sha256$100000$<saltHex>$<hashHex>`)이 반환되고 동일 PIN이라도 매 호출마다 서로 다른 솔트가 생성된다.
  - **AC-01-2**: Given 기존 무솔트 SHA-256 해시가 저장된 상태에서, When 올바른 PIN으로 `KioskManager.verifyPin(pin)`을 호출하면, Then 검증이 `true`를 반환하고 저장된 해시가 자동으로 PBKDF2 솔트 포맷으로 업그레이드된다.
  - **AC-01-3**: Given 잘못된 PIN이 연속 5회 입력될 때, When `verifyPin`이 호출되면, Then 상수 시간 비교로 `false`를 반환하고 기존 지수 백오프(30초→60초→120초→최대 15분) 잠금이 작동한다.

## US-02: Cloud Run 다중 인스턴스 대응 분산 스로틀링 (`FR-02`)
- **As a** 보호자/원격 관리자(`P-02`) 및 개발자/운영자(`P-03`),
- **I want** 페어링 코드 인증 실패 및 기기 생성 속도 제한 상태가 추상화된 `RateLimitStore`(운영: Firestore `rate_limits/{key}`, 테스트: 메모리)로 관리되기를 원한다,
- **So that** Cloud Run 인스턴스가 여러 개로 확장되거나 재시작되어도 브루트포스 및 기기 남발 공격이 일관되게 차단된다.
- **인수 조건 (Acceptance Criteria)**:
  - **AC-02-1**: Given 동일 `IP|deviceId`에서 10분 내 페어링 인증이 10회 실패한 뒤, When 11번째 요청이 도달하면, Then HTTP 429와 일반화된 오류 JSON이 반환된다.
  - **AC-02-2**: Given 동일 IP에서 60분 내 `/api/admin/create` 요청이 10회 성공한 뒤, When 11번째 요청이 도달하면, Then HTTP 429가 반환된다.
  - **AC-02-3**: Given `firestore.rules`가 적용된 상태에서, When 웹 클라이언트가 `rate_limits/{key}`에 직접 읽기/쓰기를 시도하면, Then 모든 요청이 거부(`allow read, write: if false`)되고 기존 `devices/{deviceId}` 스키마 규칙은 100% 호환 유지된다.

## US-03: 웹 보안 헤더, 입력 검증 및 안전 실패 오류 처리 (`FR-03`)
- **As a** 보호자/원격 관리자(`P-02`) 및 개발자/운영자(`P-03`),
- **I want** `admin-web`이 엄격한 HTTP 보안 헤더, 256KB 본문 제한, 전용 입력 검증 모듈 및 fail-closed 전역 오류 처리기를 적용하기를 원한다,
- **So that** XSS, 클릭재킹, 과대 payload, 내부 스택 트레이스 노출 및 잘못된 입력으로 인한 데이터 오염을 원천 차단한다.
- **인수 조건 (Acceptance Criteria)**:
  - **AC-03-1**: Given 임의의 `admin-web` HTML/API 응답에서, When 응답 헤더를 검사하면, Then `Content-Security-Policy`(`unsafe-inline`/`unsafe-eval` 없음), `Strict-Transport-Security` (`max-age=31536000; includeSubDomains`), `X-Content-Type-Options: nosniff`, `X-Frame-Options: DENY`, `Referrer-Policy: strict-origin-when-cross-origin`이 모두 설정되고 `X-Powered-By`가 제거되어 있다.
  - **AC-03-2**: Given 256KB 초과 JSON 본문이나 허용 패턴을 벗어난 `deviceId`/`pairingCode`/`packageName`/`HH:MM`/`command`가 전송될 때, When API 핸들러가 처리하면, Then 400 또는 413 응답으로 거부된다.
  - **AC-03-3**: Given 내부 예외가 발생한 API 요청에서, When 전역 오류 처리기가 응답을 생성하면, Then HTTP 500과 `{ error: "Internal server error", requestId }`만 반환하며 스택 트레이스나 파일 경로가 포함되지 않는다.

## US-04: 상태 점검 엔드포인트 및 민감 정보 마스킹 구조화 로깅 (`FR-04`)
- **As a** 개발자/운영자(`P-03`),
- **I want** `GET /healthz` · `GET /readyz` 상태 점검과 JSON 구조화 로깅(민감 필드 마스킹 포함)을 원한다,
- **So that** Cloud Run 로드 밸런서가 비정상 인스턴스를 자동 격리하고 Cloud Logging에서 보안·장애 이벤트를 안전하게 추적할 수 있다.
- **인수 조건 (Acceptance Criteria)**:
  - **AC-04-1**: Given 서버 프로세스가 실행 중일 때, When `GET /healthz`를 호출하면, Then HTTP 200과 `{ ok: true, status: "alive" }`를 반환한다.
  - **AC-04-2**: Given Firestore 연결이 정상일 때 `GET /readyz`는 3,000 ms 이내에 HTTP 200을 반환하고, Firestore 조회가 실패하거나 3,000 ms를 초과하면 HTTP 503을 반환한다.
  - **AC-04-3**: Given 인증 실패·429 스로틀링·오류 이벤트가 로그로 출력될 때, When JSON 로그를 파싱하면, Then `timestamp`, `requestId`, `level`, `event`, `message`가 포함되고 `pairingCode`, `pin`, `Authorization` 토큰 원문은 절대 노출되지 않는다.

## US-05: 서명 키·비밀번호 및 서버 URL 외부화 (`FR-05`)
- **As a** 개발자/운영자(`P-03`),
- **I want** APK 빌드 스크립트에서 서명 비밀번호·SDK 경로·버전과 앱의 기본 서버 URL을 외부 설정/환경변수로 주입하고 HTTPS만 허용하기를 원한다,
- **So that** 소스 저장소에 비밀 정보가 하드코딩되지 않고 환경별 빌드·배포가 안전하게 분리된다.
- **인수 조건 (Acceptance Criteria)**:
  - **AC-05-1**: Given `SIGNING_STORE_PASS` 등 필수 환경변수가 미설정된 상태에서, When `--dev-debug` 없이 `build_apk.sh` 또는 `admin-app/build_apk.sh`를 실행하면, Then 기본 비밀번호로 fallback하지 않고 0이 아닌 종료 코드로 즉시 중단된다.
  - **AC-05-2**: Given `APP_SERVER_URL`이 `http://`로 설정되거나 런타임에 `http://` URL이 입력될 때, When URL 검증 로직이 실행되면, Then 비-HTTPS URL은 거부되고 `https://`만 허용된다.
  - **AC-05-3**: Given `signing/signing.env`가 `.gitignore`에 등록되어 있을 때, When 저장소를 점검하면, Then 빌드 스크립트에 평문 비밀번호 리터럴이 하드코딩되어 있지 않다.

## US-06: Android 예외 로깅 개선, 타임아웃 및 오프라인 복원력 (`FR-06`)
- **As a** 학습자(`P-01`) 및 개발자/운영자(`P-03`),
- **I want** Android 코드의 무음 예외 삼킴을 제거하고 명시적 HTTP 타임아웃과 동기화 지수 백오프를 적용하기를 원한다,
- **So that** 네트워크 장애 시 앱이 멈추지 않고 로컬 캐시 정책으로 정상 동작하며, 현장 오류 원인을 `logcat`으로 진단할 수 있다.
- **인수 조건 (Acceptance Criteria)**:
  - **AC-06-1**: Given `app/` 및 `admin-app/` Java 소스 전체를 정적 점검할 때, When `catch (Exception ignored) {}` 패턴을 검색하면, Then 무음 삼킴이 0건이며 모든 예외가 `KioskLogger`(민감 정보 마스킹 포함)로 기록된다.
  - **AC-06-2**: Given `CloudSyncManager` 및 `AdminApiClient`가 HTTP 요청을 생성할 때, When 연결 옵션을 확인하면, Then 연결 타임아웃 8,000 ms, 읽기 타임아웃 10,000 ms가 설정되고 `finally`에서 연결/스트림이 해제된다.
  - **AC-06-3**: Given 클라우드 동기화가 연속 실패할 때, When 다음 동기화 주기를 계산하면, Then 20초→40초→80초→160초→최대 300초로 지수 백오프되고 성공 시 즉시 20초로 복귀하며 오프라인 중에도 로컬 키오스크·타이머가 유지된다.

## US-07: `app/` 거대 클래스 구조 분리 및 순수 Java 로직 테스트화 (`FR-07`)
- **As a** 개발자/운영자(`P-03`) 및 학습자(`P-01`),
- **I want** `app/.../MainActivity.java`(1,567줄)을 책임별 클래스와 순수 Java 도메인 모듈로 분리하기를 원한다,
- **So that** 유지보수성과 테스트 용이성을 높이면서 기존 홈 그리드·타이머·원격 명령·관리자 메뉴 기능을 회귀 없이 유지한다.
- **인수 조건 (Acceptance Criteria)**:
  - **AC-07-1**: Given `app/` 리팩터링 완료 후, When 파일 구성을 확인하면, Then `PinHasher`, `TimePolicyCalculator`, `RemoteCommandParser`, `KioskLogger`, `AdminMenuController`, `RemoteCommandExecutor`가 분리되어 있으며 기존 Android SDK CLI 빌드(`aapt2`/`javac --release 8`/`d8`)와 호환된다.
  - **AC-07-2**: Given `PinHasher`, `TimePolicyCalculator`, `RemoteCommandParser`에 대해, When JVM 단위 테스트 및 속성 기반 테스트(PBT)를 실행하면, Then Android SDK 의존성 없이 100% 통과한다.

## US-08: `admin-app/` 거대 클래스 구조 분리 및 입력 검증 테스트화 (`FR-08`)
- **As a** 보호자/원격 관리자(`P-02`) 및 개발자/운영자(`P-03`),
- **I want** `admin-app/.../MainActivity.java`(783줄)을 UI·네트워크·저장소·다이얼로그·입력검증 모듈로 분리하기를 원한다,
- **So that** 네트워크 타임아웃·HTTPS 강제·입력 검증 로직이 독립적으로 테스트 가능하고 기존 원격 제어 UX가 유지된다.
- **인수 조건 (Acceptance Criteria)**:
  - **AC-08-1**: Given `admin-app/` 리팩터링 완료 후, When 파일 구성을 확인하면, Then `AdminApiClient`, `AdminPrefsStore`, `AdminDialogs`, `AdminInputValidator`, `KioskLogger`가 분리되어 있고 기존 CLI 빌드(`javac --release 8`)와 호환된다.
  - **AC-08-2**: Given `AdminInputValidator`에 대해, When JVM 단위 테스트 및 PBT를 실행하면, Then 기기 ID, 페어링 코드, HTTPS URL, `HH:MM`, PIN 검증 규칙이 100% 통과한다.

## US-09: `admin-web/` 백엔드 DI 모듈화 및 SPA 정적 파일 분리 (`FR-09`)
- **As a** 보호자/원격 관리자(`P-02`) 및 개발자/운영자(`P-03`),
- **I want** `admin-web/server.js`를 의존성 주입 가능한 백엔드 모듈로 분리하고 `public/index.html`을 HTML/CSS/JS로 분리하기를 원한다,
- **So that** 인라인 스크립트 제거로 엄격한 CSP를 준수하고, 백엔드 핵심 로직과 API 엔드포인트를 단위·통합·PBT로 자동 검증할 수 있다.
- **인수 조건 (Acceptance Criteria)**:
  - **AC-09-1**: Given `admin-web/src/` 모듈(`validators.js`, `rate-limiter.js`, `security-middleware.js`, `app.js`)이 분리되었을 때, When `createApp()`에 모의(mock) Firestore/Auth와 `InMemoryRateLimitStore`를 주입해 테스트를 실행하면, Then 모든 API 엔드포인트 통합 테스트와 순수 함수 단위/PBT 테스트가 100% 통과한다.
  - **AC-09-2**: Given `admin-web/public/` 디렉터리를 확인할 때, When `index.html`, `styles.css`, `app.js`를 검사하면, Then `index.html`에 인라인 `<script>` 코드나 인라인 `<style>` 블록이 0건이며 기존 대시보드 기능이 유지된다.
