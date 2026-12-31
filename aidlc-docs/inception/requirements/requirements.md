# 요구사항 명세서 (Requirements Specification)

## 1. 의도 분석 요약 (Intent Analysis Summary)
- **사용자 요청**: `study-kiosk-launcher` 전체 시스템(`app/`, `admin-app/`, `admin-web/`, `deployment-scripts`)을 대상으로 보안 및 안정성 강화(솔트 해시 PIN, Cloud Run 분산 스로틀링, 서명 키/URL 설정 외부화, 예외 로깅 개선 등)와 거대 파일 구조 분리·리팩터링을 수행하고, 기존 순수 Android SDK CLI 빌드 및 Firestore `devices/{deviceId}` 스키마 호환성을 유지하면서 단위 테스트, API/Firestore 규칙 통합 테스트, 속성 기반 테스트(PBT), 코드 품질·보안 점검을 완수한다.
- **요청 유형**: Security & Stability Hardening + Structural Refactoring + Automated Testing (Brownfield Enhancement)
- **범위 추정**: System-wide (4개 컴포넌트 전체: `app`, `admin-app`, `admin-web`, `deployment-scripts`)
- **복잡도 추정**: Complex (Android Java 8 CLI 빌드 제약 + Node.js/Express + Firestore 보안 규칙 + 3개 확장 규칙 `security-baseline`, `resiliency-baseline`, `property-based-testing` 전면 강제)
- **요구사항 깊이**: Comprehensive

---

## 2. 질문 답변 추적표 (Q1–Q15 Traceability)

| 질문 | 사용자 답변 | 반영 위치 |
|---|---|---|
| Q1 (핵심 작업 유형) | `C` 보안 및 안정성 강화 | FR-01 ~ FR-06, NFR-01 ~ NFR-04 |
| Q2 (대상 컴포넌트) | `D` 전체 시스템 (`app/`, `admin-app/`, `admin-web/`, `deployment-scripts`) | FR-01 ~ FR-09, 5절 제약 조건 |
| Q3 (최우선 항목) | `D` 거대 파일 구조 분리 및 리팩터링 | FR-07, FR-08, FR-09, NFR-06 |
| Q4 (호환성 제약) | `A` 순수 Android SDK CLI 빌드 + Firestore `devices/{deviceId}` 완전 호환 | 5절 제약 조건 (CON-01 ~ CON-03) |
| Q5 (완료 기준) | `B` 단위 + API/Firestore 규칙 통합 테스트 + 코드 품질·보안 점검 | NFR-07, NFR-08 |
| Q6 (보안 확장) | `A` Yes (전체 SECURITY 규칙 차단성 강제) | NFR-01, NFR-02, 6.1절 |
| Q7 (복원력 확장) | `A` Yes (RESILIENCY 기준 적용) | NFR-03, NFR-04, NFR-05, 6.2절 |
| Q8 (PBT 확장) | `A` Yes (전체 PBT 규칙 차단성 강제) | NFR-07, 6.3절 |
| Q9 (RTO/RPO & DR) | `E` 단일 리전 배포, 멀티 존 가용성 의존 (리전 간 DR 불필요) | NFR-04 |
| Q10 (변경 관리) | `B` 가벼운 변경 관리 프로세스 제안 (변경 기록 + 승인 + 롤백 메모) | NFR-05 |
| Q11 (CI/CD 도구) | `B` 현재 런타임에 맞는 CI/CD 파이프라인 정의 제안 | NFR-05, NFR-08 |
| Q12 (롤백 방식) | `A` 이전 산출물/리비전 버전 고정 롤백 | NFR-05 |
| Q13 (배포 방식) | `B` Rolling (Cloud Run 신규 리비전 점진 배포) | NFR-05 |
| Q14 (리전 구성) | `A` 단일 리전, 멀티 존 (`asia-southeast1`) | NFR-04 |
| Q15 (장애 대응) | `B` 가벼운 장애 대응 및 COE 프로세스 제안 | NFR-05 |

---

## 3. 기능 요구사항 (Functional Requirements)

### FR-01: 적응형 솔트 해시 PIN 저장 및 무중단 마이그레이션 (`app/`)
- `KioskManager`의 관리자 PIN 해싱을 기존 솔트 없는 단일 SHA-256에서 **16바이트 `SecureRandom` 솔트 + `PBKDF2WithHmacSHA256` (100,000회 반복, 256비트 키)** 방식으로 전환한다 (`SECURITY-12`).
- 기존 기기에 저장된 레거시 무솔트 SHA-256 해시 PIN과 100% 하위 호환을 유지한다: 최초 `verifyPin()` 성공 시 레거시 해시를 검증한 뒤 즉시 신규 PBKDF2 솔트 해시로 자동 업그레이드 저장한다.
- PIN 비교는 상수 시간 비교(`MessageDigest.isEqual`)를 사용한다.
- 기존 지수 백오프 잠금 정책(5회 실패 후 30초 → 60초 → 120초 → 최대 15분)을 유지한다.

### FR-02: Cloud Run 다중 인스턴스 대응 분산 스로틀링 (`admin-web/`)
- `admin-web/server.js`의 메모리 기반 `authFailures` 및 `createCounts` 맵을 추상화된 `RateLimitStore` 인터페이스로 분리하고, 운영 환경에서는 Cloud Firestore 별도 컬렉션(`rate_limits/{key}`)을 사용하는 트랜잭션 기반 분산 스로틀링 구현체를 제공한다 (`SECURITY-11`, `SECURITY-12`).
- 기존 `devices/{deviceId}` 스키마는 일절 변경하지 않으며, `firestore.rules`에서 `rate_limits/{key}`에 대한 클라이언트 직접 읽기/쓰기는 기본 거부(`allow read, write: if false`)로 차단해 `firebase-admin` 서버 전용으로 보호한다 (`SECURITY-06`, `SECURITY-08`).
- 로컬 개발 및 단위 테스트 환경에서는 동일 인터페이스의 메모리 구현체(`InMemoryRateLimitStore`)를 주입할 수 있어야 한다.
- 스로틀링 임계값은 기존 정책을 유지한다: 인증 실패 `IP|deviceId`당 10분 내 10회 초과 시 429 반환, 기기 생성 IP당 60분 내 10회 초과 시 429 반환.

### FR-03: HTTP 보안 헤더, CORS 제한 및 입력 검증 강화 (`admin-web/`)
- `admin-web/server.js`에 보안 헤더 미들웨어를 추가하여 HTML 및 API 응답에 다음 헤더를 강제 설정한다 (`SECURITY-04`):
  - `Content-Security-Policy` (외부 CDN 스크립트 출처 `https://www.gstatic.com` 및 Firebase Auth/Firestore 엔드포인트만 명시 허용, 인라인 스크립트/스타일 제거로 `unsafe-inline` 미사용)
  - `Strict-Transport-Security: max-age=31536000; includeSubDomains`
  - `X-Content-Type-Options: nosniff`
  - `X-Frame-Options: DENY`
  - `Referrer-Policy: strict-origin-when-cross-origin`
- 요청 본문 크기 제한(`express.json({ limit: '256kb' })`)과 명시적 입력 타입/길이/허용목록 검증(`DEVICE_ID_RE`, `PAIRING_CODE_RE`, `PACKAGE_NAME_RE`, `HHMM_RE`, `COMMAND_RE`, 문자열 최대 길이, `apps` 최대 250개)을 전용 검증 모듈로 분리한다 (`SECURITY-05`, `SECURITY-11`).
- `X-Powered-By` 헤더를 비활성화하고, 운영 환경 오류 응답에서는 스택 트레이스 및 내부 경로를 절대 노출하지 않으며 일반화된 오류 메시지와 `requestId`만 반환한다 (`SECURITY-09`, `SECURITY-15`).
- 모든 외부 호출 및 Express 라우트 진입점에 전역 오류 처리 미들웨어와 닫힌 상태 실패(fail-closed) 가드를 적용한다 (`SECURITY-15`).

### FR-04: 상태 점검 엔드포인트 및 구조화 로깅 (`admin-web/`)
- `admin-web/server.js`에 다음 상태 점검 엔드포인트를 추가한다 (`RESILIENCY-06`):
  - `GET /healthz`: 프로세스 생존 여부를 확인하는 얕은 상태 점검 (200 OK, `{ ok: true, status: "alive" }`).
  - `GET /readyz`: Cloud Firestore 연결 상태를 타임아웃(3,000 ms 이내)으로 확인하는 깊은 상태 점검 (정상 시 200 OK, 실패 시 503 Service Unavailable).
- `admin-web/server.js`에 JSON 구조화 로거를 도입하여 모든 요청 및 보안 이벤트(인증 실패, 429 스로틀링, 권한 거부, 원격 명령 등록, 미처리 예외)를 `timestamp`, `requestId`, `level`, `event`, `message` 필드로 stdout(Cloud Logging 자동 수집 대상)에 출력한다 (`SECURITY-03`, `SECURITY-14`, `RESILIENCY-05`).
- 로그 출력 전 필터를 통해 `pairingCode`, `pin`, `Authorization` 헤더, Firebase ID 토큰 등 민감 필드를 자동 마스킹/제외한다 (`SECURITY-03`).

### FR-05: 서명 키·비밀번호 및 서버 URL 설정 외부화 (`deployment-scripts`, `app/`, `admin-app/`)
- `build_apk.sh` 및 `admin-app/build_apk.sh`에서 하드코딩된 키스토어 비밀번호(`android`), 키 별칭, Android SDK 경로(`/opt/android-sdk`), 버전 코드/이름(`versionCode`, `versionName`)을 환경 변수 또는 로컬 미추적 설정 파일(`signing/signing.env`, `.gitignore` 등록)로 외부화한다 (`SECURITY-09`, `SECURITY-12`).
- 필수 서명 환경 변수가 누락된 상태에서 릴리즈 빌드를 시도하면 기본 비밀번호로 fallback하지 않고 즉시 오류로 중단한다(fail-closed). 단, 개발용 명시적 플래그(`--dev-debug`) 사용 시에만 개발용 임시 키스토어를 허용한다.
- `app/`과 `admin-app/`의 기본 서버 URL(`DEFAULT_SERVER_URL`)을 빌드 시 주입 가능한 리소스(`res/values/config.xml` 또는 빌드 시 생성되는 `BuildConfig.java`)로 외부화하고, 런타임에는 HTTPS(`https://`) 프로토콜만 허용하도록 검증한다 (`SECURITY-01`).

### FR-06: Android 예외 로깅 개선 및 안전 실패 처리 (`app/`, `admin-app/`)
- `app/`과 `admin-app/` 전역의 무음 예외 삼킴(`catch (Exception ignored) {}`)을 제거하고, 전용 경량 로거(`KioskLogger`, `android.util.Log` 기반, 민감 정보 마스킹 포함)를 통해 태그·메서드명·예외 유형을 기록한다 (`SECURITY-03`, `SECURITY-15`).
- 모든 네트워크 호출(`HttpURLConnection`)에 명시적 연결 타임아웃(8,000 ms) 및 읽기 타임아웃(10,000 ms)을 설정하고, `finally` 블록에서 스트림과 연결을 반드시 해제한다 (`RESILIENCY-10`, `SECURITY-15`).
- `CloudSyncManager`에 연속 동기화 실패 시 지수 백오프(20초 → 40초 → 80초 → 최대 300초) 및 오프라인 우아한 기능 저하(로컬 캐시 정책으로 키오스크·타이머 정상 동작 유지)를 명시적으로 보장한다 (`RESILIENCY-10`).

### FR-07: `app/` 거대 클래스 `MainActivity.java` 구조 분리 및 리팩터링
- 기존 `app/src/main/java/com/study/kiosklauncher/MainActivity.java`(1,567줄)을 단일 책임 원칙에 따라 다음 모듈로 분리하되, 기존 사용자 UI 동작과 기능을 100% 보존한다:
  - `MainActivity.java`: 생명주기, 홈 앱 그리드 렌더링, 드래그 정렬 및 최상위 이벤트 조율
  - `AdminMenuController.java`: PIN 인증 다이얼로그, 관리자 설정 메뉴, 앱 허용/시간 제한 설정 다이얼로그
  - `RemoteCommandExecutor.java`: 원격 명령(`extend`, `reset`, `toast`, `home`, `locate`, `setpin`) 파싱·검증·실행 및 원격 메시지 알림 처리
  - `PinHasher.java` / `TimePolicyCalculator.java` (순수 Java 모듈, Android 프레임워크 비의존): PBKDF2 PIN 해싱·검증, 1회/일일 남은 시간 계산, 취침 시간대 판정 로직을 분리하여 JVM 단위 테스트 및 속성 기반 테스트(PBT)가 직접 실행 가능하도록 구성
  - `KioskLogger.java`: 민감 정보 필터링이 포함된 구조화 Android 로거

### FR-08: `admin-app/` 거대 클래스 `MainActivity.java` 구조 분리 및 리팩터링
- 기존 `admin-app/app/src/main/java/com/study/kioskadmin/MainActivity.java`(783줄)을 다음 모듈로 분리하되, 기존 UI 및 API 동작을 100% 보존한다:
  - `MainActivity.java`: 화면 렌더링 및 사용자 상호작용 조율
  - `AdminApiClient.java`: `/api/admin/create`, `/api/admin/device`, `/api/admin/update` HTTPS 통신, 타임아웃(연결 8,000 ms / 읽기 10,000 ms), 응답 파싱 및 오류 처리
  - `AdminPrefsStore.java`: `SharedPreferences` 기반 기기 목록·인증 정보 저장/로드
  - `AdminDialogs.java`: 기기 추가/연결, 앱 시간 제한 설정, 취침 시간 설정, 원격 알림/PIN 변경 다이얼로그
  - `AdminInputValidator.java` (순수 Java 모듈): 기기 ID, 페어링 코드, 서버 URL(HTTPS 강제), `HH:MM` 시간, PIN 형식 검증 (JVM 단위 테스트 및 PBT 대상)

### FR-09: `admin-web/` 백엔드 모듈 분리 및 프론트엔드 SPA 분리
- `admin-web/server.js`(454줄)의 핵심 로직을 테스트 가능한 모듈로 분리한다:
  - `admin-web/src/validators.js`: 입력 검증, `sanitizeApp`, `sanitizeCommand`, `mergeApps` 순수 함수
  - `admin-web/src/rate-limiter.js`: `RateLimitStore` 인터페이스, `InMemoryRateLimitStore`, `FirestoreRateLimitStore`
  - `admin-web/src/security-middleware.js`: HTTP 보안 헤더(CSP/HSTS 등), `requestId` 부여, 구조화 로깅, 전역 오류 처리기
  - `admin-web/src/app.js`: 의존성 주입(DI) 가능한 Express 앱 팩토리 (`createApp({ db, auth, rateLimiter, config, logger })`) — `server.js`는 진입점 및 graceful shutdown만 담당
- `admin-web/public/index.html`(824줄)을 다음 정적 파일로 분리하여 인라인 `<script>`/`<style>`을 제거하고 엄격한 CSP(`script-src 'self' https://www.gstatic.com`, `unsafe-inline` 미사용)를 달성한다 (`SECURITY-04`):
  - `admin-web/public/index.html`: 시맨틱 마크업만 유지
  - `admin-web/public/styles.css`: 분리된 스타일시트
  - `admin-web/public/app.js`: Firebase Auth, Firestore 실시간 구독, 대시보드 UI 로직

---

## 4. 비기능 요구사항 (Non-Functional Requirements)

### NFR-01: 보안 기준 준수 (Security Baseline — `SECURITY-01` ~ `SECURITY-15`)
- **암호화 (`SECURITY-01`)**: 모든 클라이언트-서버 통신은 HTTPS(TLS 1.2 이상)만 허용하며, Android 클라이언트가 `http://` URL 설정을 거부한다. Firestore 저장 데이터 암호화는 GCP 기본 관리형 암호화를 사용한다.
- **인증·자격 증명 (`SECURITY-12`)**: PIN은 PBKDF2-HMAC-SHA256(솔트 16바이트, 반복 >= 100,000회)로 저장하고, 페어링 코드 비교는 상수 시간 비교를 사용하며, 소스 코드 및 빌드 스크립트에 하드코딩된 비밀번호·키를 두지 않는다.
- **접근 제어 (`SECURITY-06`, `SECURITY-08`)**: `GET /api/config`, `GET /healthz`, `GET /readyz`, `POST /api/admin/create`(스로틀링 보호)를 제외한 모든 API 엔드포인트는 기기 페어링 코드 또는 Firebase Auth ID 토큰 검증을 강제한다. `firestore.rules`에서 `ownerId`·`pairingCode` 불변성과 `rate_limits` 서버 전용 접근을 강제한다.
- **공급망·무결성 (`SECURITY-10`, `SECURITY-13`)**: `admin-web/package-lock.json` 또는 `bun.lock` 고정 유지, 미사용 패키지 0개, 외부 CDN 스크립트 버전 고정 및 가능 시 SRI 해시 검증(Firebase ESM 모듈의 CDN 제약 시 근거 문서화), CI에서 `npm audit` 취약점 검사 실행.

### NFR-02: 보안 로깅·경보 및 예외 처리 (`SECURITY-02`, `SECURITY-03`, `SECURITY-14`, `SECURITY-15`)
- `admin-web` 모든 API 요청과 보안 이벤트(인증 실패, 429 초과, 403 거부, 500 오류)를 JSON 구조화 로그로 기록하며, Cloud Logging 보존 기간 최소 90일 정책을 배포/운영 문서에 명시한다.
- Cloud Run 요청 로그(네트워크 중계 접근 로그) 및 인증 실패 급증(5분 내 20회 이상) 경보 기준을 운영 설정에 정의한다.
- Java 및 Node.js 코드에서 처리되지 않은 예외나 무음 `catch (Exception ignored) {}`가 0건이어야 한다.

### NFR-03: 복원력 및 장애 격리 (`RESILIENCY-01`, `RESILIENCY-06`, `RESILIENCY-09`, `RESILIENCY-10`)
- **워크로드 중요도 분류 (`RESILIENCY-01`)**:
  - `app` (학습 런처): **Critical** — 오프라인 상태에서도 로컬 캐시 정책으로 키오스크·타이머·링크차단이 중단 없이 동작해야 함.
  - `admin-web` (Express API + Firestore): **High** — 중단 시 원격 정책 변경·위치 조회·원격 명령이 지연되나 학습 기기 로컬 제어는 유지됨.
  - `admin-app` (관리자 APK): **Medium** — 중단 시 웹 대시보드(`admin-web`)로 대체 제어 가능.
  - `deployment-scripts`: **Low** — 신규 기기 프로비저닝 및 업데이트 시에만 사용.
- **타임아웃 및 재시도 (`RESILIENCY-10`)**: Android HTTP 연결 타임아웃 8,000 ms / 읽기 타임아웃 10,000 ms, Firestore 헬스체크 타임아웃 3,000 ms, `CloudSyncManager` 지수 백오프(20초 ~ 300초).
- **자동 확장 한도 (`RESILIENCY-09`)**: Cloud Run 서비스 설정에 최소 인스턴스 0(비용 최적화, 콜드 스타트 허용 범위 5초 이내), 최대 인스턴스 10, 요청 동시성 80을 명시적으로 정의한다.

### NFR-04: 가용성·복구 목표 및 리전 구성 (`RESILIENCY-02`, `RESILIENCY-08`, `RESILIENCY-11`, `RESILIENCY-12`, `RESILIENCY-13`)
- **리전 구성**: 단일 리전 멀티 존 (`asia-southeast1`, Cloud Run 서버리스 멀티 존 + Cloud Firestore 단일 리전 멀티 존 복제). 리전 간 DR은 비적용(Q9 `E`, Q14 `A`).
- **목표 지표**:
  - `admin-web` 월간 가용성 목표(SLA): **99.5%** (월 허용 중단 시간 약 3.6시간, 가정/개인 학습 관리 용도에 부합).
  - **RTO**: 30분 이내 (Cloud Run 이전 리비전 전환 또는 재배포).
  - **RPO**: 24시간 이내 (Firestore 일일 자동 스케줄 백업, 보존 기간 30일, 저장 시 암호화 활성화).
- **복구 절차**: Cloud Run 리비전 롤백 및 Firestore 백업 복원 런북을 설계·운영 단계 산출물에 문서화한다.

### NFR-05: 변경 관리, CI/CD, 배포·롤백 및 장애 대응 (`RESILIENCY-03`, `RESILIENCY-04`, `RESILIENCY-14`, `RESILIENCY-15`)
- **변경 관리 (Q10 `B`)**: 경량 변경 관리 절차(PR 기반 변경 기록 + 테스트 통과 + 승인 + 롤백 대상 버전 명시)를 정의한다.
- **CI/CD (Q11 `B`)**: GitHub Actions 기반 CI 워크플로우 제안 및 정의 (Node.js 단위/통합/PBT 테스트 + Java 순수 로직 단위/PBT 테스트 + APK CLI 빌드 검증 + 보안 점검).
- **배포 및 롤백 전략 (Q12 `A`, Q13 `B`)**: Cloud Run 신규 리비전 점진 배포(Rolling), 실패 시 이전 검증 리비전으로 트래픽 100% 즉시 되돌림(버전 고정 롤백). APK는 버전 태그가 부여된 이전 릴리즈 APK 재설치로 롤백.
- **장애 대응 (Q15 `B`)**: 경량 장애 대응 및 COE(Correction of Errors) 템플릿(감지 → 격리/롤백 → 복구 검증 → 5-Why 원인 분석 → 재발 방지 과제)을 정의한다.

### NFR-06: 코드 구조 및 유지보수성
- 분리 대상 거대 파일 3곳(`app/.../MainActivity.java`, `admin-app/.../MainActivity.java`, `admin-web/public/index.html`)에서 비즈니스 로직·네트워크·다이얼로그·스타일/스크립트를 분리하여, 각 분리 모듈이 단일 책임을 갖고 신규/리팩터링된 핵심 로직 파일이 500줄 이하를 유지하도록 한다.
- 기존 `app/`과 `admin-app/`의 모든 사용자 대면 기능(홈 그리드, 드래그 정렬, 테마 전환, LockTask, 링크차단, 타이머 오버레이, 취침 잠금, 클라우드 동기화, 원격 명령 6종, 위치 조회)은 기능 회귀 없이 동일하게 동작해야 한다.

### NFR-07: 자동화 테스트 및 속성 기반 테스트 (PBT — `PBT-01` ~ `PBT-10`)
- **JavaScript (`admin-web/`)**: Node.js 내장 `node:test` + `fast-check`(devDependency)를 사용하여 단위 테스트, HTTP API 통합 테스트, Firestore 보안 규칙 검증 테스트, 그리고 속성 기반 테스트(PBT, 최소 100회 반복, seed 출력 및 축소 활성화)를 구축한다.
- **Java (`app/`, `admin-app/` 순수 비즈니스 로직)**: 기존 순수 Android SDK CLI 빌드 제약(`CON-01`)을 유지하면서, Android 프레임워크 비의존 순수 Java 로직(`PinHasher`, `TimePolicyCalculator`, `AdminInputValidator`, `RemoteCommandParser`)에 대해 별도 테스트 디렉터리에서 단위 테스트 및 속성 기반 테스트(seed 재현·축소 지원)를 실행할 수 있도록 구성한다. (구체적인 Java PBT 프레임워크/러너 선택은 NFR Requirements 단계에서 `PBT-09` 기준으로 확정한다.)
- **예시 기반 + PBT 병행 (`PBT-10`)**: 모든 핵심 비즈니스 경로에 예시 기반 테스트와 속성 기반 테스트를 모두 작성하고 파일/클래스 단위로 명확히 분리한다.

### NFR-08: 코드 품질 및 보안 점검 통과
- 모든 단위 테스트, API/Firestore 규칙 통합 테스트, PBT 스위트 100% 통과.
- `app/` 및 `admin-app/` CLI 빌드 스크립트 구문/빌드 검증 및 `admin-web` 서버 기동·`/healthz` 응답 확인.
- `security-baseline` 15개 규칙, `resiliency-baseline` 15개 규칙, `property-based-testing` 10개 규칙에 대해 차단성 미준수 항목 0건 달성.

---

## 5. 제약 조건 (Constraints)
- **CON-01 (Android CLI 빌드 호환)**: `app/`과 `admin-app/`의 프로덕션 빌드는 Gradle 및 외부 런타임 라이브러리 없이 기존 Android SDK CLI 파이프라인(`aapt2`, `javac --release 8`, `d8`, `zipalign`, `apksigner`, `minSdk 23`, `targetSdk 34`)으로 빌드 가능해야 한다.
- **CON-02 (Firestore 스키마 호환)**: 기존 Cloud Firestore `devices/{deviceId}` 문서 필드 구조와 타입, 의미는 100% 하위 호환을 유지해야 한다. 기존에 설치된 학습 기기 및 관리자 앱과 통신이 깨지면 안 된다.
- **CON-03 (코드 위치 규칙)**: 모든 애플리케이션 코드와 테스트 코드는 작업 공간 루트(`app/`, `admin-app/`, `admin-web/`, 루트 스크립트)에 위치하며 `aidlc-docs/` 내부에는 문서만 작성한다.

---

## 6. 확장 규칙 준수 요약 (Requirements Analysis Stage)

### 6.1 보안 준수 (Security Compliance)
- **Compliant (요구사항 반영 완료)**: `SECURITY-01` (FR-05, NFR-01), `SECURITY-03` (FR-04, FR-06, NFR-02), `SECURITY-04` (FR-03, FR-09), `SECURITY-05` (FR-03), `SECURITY-06` (FR-02, NFR-01), `SECURITY-08` (FR-02, NFR-01), `SECURITY-09` (FR-03, FR-05), `SECURITY-10` (NFR-01), `SECURITY-11` (FR-02, FR-03, FR-07, FR-08, FR-09), `SECURITY-12` (FR-01, FR-02, FR-05, NFR-01), `SECURITY-13` (NFR-01), `SECURITY-14` (FR-04, NFR-02), `SECURITY-15` (FR-03, FR-06, NFR-02).
- **N/A (현 단계 비적용 — 설계/인프라 단계 평가)**: `SECURITY-02` (Cloud Run 관리형 접근 로그 설정은 Infrastructure Design/Operations에서 검증), `SECURITY-07` (Cloud Run 서버리스 모델로 커스텀 VPC/서브넷 미사용, Infrastructure Design에서 확인).
- **Non-Compliant (차단성 발견 사항)**: 없음 (0건).

### 6.2 복원력 준수 (Resiliency Compliance)
- **Compliant (요구사항 반영 및 사용자 결정 수집 완료)**: `RESILIENCY-01` (NFR-03), `RESILIENCY-02` (Q9 `E`, NFR-04), `RESILIENCY-03` (Q10 `B`, NFR-05), `RESILIENCY-04` (Q11 `B`, Q12 `A`, Q13 `B`, NFR-05), `RESILIENCY-05` (FR-04, NFR-02), `RESILIENCY-06` (FR-04), `RESILIENCY-08` (Q14 `A`, NFR-04), `RESILIENCY-09` (NFR-03), `RESILIENCY-10` (FR-06, NFR-03), `RESILIENCY-11` (NFR-04), `RESILIENCY-12` (NFR-04), `RESILIENCY-13` (NFR-04), `RESILIENCY-15` (Q15 `B`, NFR-05).
- **N/A (현 단계 비적용 — 후속 단계에서 확인)**: `RESILIENCY-07` (복원력 경보/용량 모니터링은 NFR Design/Operations에서 상세화), `RESILIENCY-14` (복원력 테스트 방식 확인 질문은 `resiliency-baseline.md` 규정에 따라 NFR Design 단계에서 질문).
- **Non-Compliant (차단성 발견 사항)**: 없음 (0건).

### 6.3 PBT 준수 (PBT Compliance)
- **Compliant (요구사항 반영 완료)**: `PBT-09`, `PBT-10` (NFR-07에 테스트 전략 및 예시 기반 병행 원칙 반영).
- **N/A (현 단계 비적용 — Functional Design / NFR Requirements / Code Generation / Build and Test 단계 적용)**: `PBT-01` ~ `PBT-08` (`property-based-testing.md` 강제 통합 표 기준, Requirements Analysis 단계에서는 상세 속성 식별 및 코드 생성 전 단계이므로 N/A).
- **Non-Compliant (차단성 발견 사항)**: 없음 (0건).
