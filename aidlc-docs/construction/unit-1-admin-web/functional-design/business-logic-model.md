# Unit 1 Functional Design (`unit-1-admin-web`)

## 1. 비즈니스 규칙 및 로직 모델
- **입력 검증 (`validators.js`, `AC-03-2`)**:
  - `DEVICE_ID_RE = /^[A-Z0-9-]{4,32}$/`, `PAIRING_CODE_RE = /^[A-Z0-9]{4,16}$/`, `PACKAGE_NAME_RE = /^[A-Za-z0-9._]{1,255}$/`, `HHMM_RE = /^([01]?\d|2[0-3]):[0-5]\d$/`, `MAX_APPS = 250`.
  - `sanitizeApp(raw)`: 비유효 패키지명 거부(`null`), `label` 최대 80자(빈 경우 `packageName`), `sessionLimitMin`/`dailyLimitMin` `[0, 1440]` 클램프, `remainingSec` `[-1, 86400]` 클램프, `usedSec` `[0, 86400]` 클램프, `allowed`/`bgAudio` 불리언 정규화.
  - `sanitizeCommand(raw)`: 허용 접두사(`extend:<pkg>:<1..1440>`, `reset:<pkg>`, `toast:<1..180자>`, `home`, `locate`, `setpin:<4..16자 숫자>`) 외 거부, 최대 200자.
  - `mergeApps(existingApps, incomingApps, pushLocal)`: 중복 `packageName` 제거, 최대 250개 제한. `pushLocal === false`면 정책 필드(`allowed`, `sessionLimitMin`, `dailyLimitMin`, `bgAudio`)는 서버 기존값 우선, 사용량(`remainingSec`, `usedSec`)과 `label`은 기기값 우선. `pushLocal === true`면 기기 정책값 우선.
  - `safeEqual(a, b)`: SHA-256 해시 후 `crypto.timingSafeEqual` 상수 시간 비교.
- **분산 스로틀링 (`rate-limiter.js`, `AC-02-1`, `AC-02-2`)**:
  - 인증 실패: `IP|deviceId` 키, 10분 윈도우(`600,000 ms`) 내 10회 초과 시 차단(429). 인증 성공 시 카운터 초기화.
  - 기기 발급: `IP` 키, 60분 윈도우(`3,600,000 ms`) 내 10회 초과 시 차단(429).
  - 운영 환경: `FirestoreRateLimitStore`가 `rate_limits/{sha256(scope:key)}` 문서에 트랜잭션으로 `count`, `resetAt`을 원자적 갱신.
- **HTTP 보안·관측성 (`security-middleware.js`, `AC-03-1`, `AC-03-3`, `AC-04-1~3`)**:
  - 보안 헤더: `Content-Security-Policy`, `Strict-Transport-Security`, `X-Content-Type-Options`, `X-Frame-Options`, `Referrer-Policy`, `X-Powered-By` 제거.
  - 구조화 로거: `timestamp`, `requestId`, `level`, `event`, `message` JSON 출력 + `pairingCode`/`pin`/`authorization`/`token` 재귀 마스킹.
  - `/healthz`: 프로세스 생존 200 OK; `/readyz`: Firestore `limit(1)` 조회에 3,000 ms 타임아웃 적용(성공 200, 실패/타임아웃 503).

## 2. 테스트 가능한 속성 (Testable Properties — `PBT-01`)

| 대상 함수/모듈 | 속성 분류 | 불변 조건 / 명세 |
|---|---|---|
| `sanitizeApp(raw)` | **멱등성 (Idempotence, `PBT-04`)** | 유효 입력 `x`에 대해 `sanitizeApp(sanitizeApp(x))`는 `sanitizeApp(x)`와 깊게 동등하다. |
| `sanitizeApp(raw)` | **불변 조건 (Invariant, `PBT-03`)** | 반환값이 non-null이면 항상 `0 <= sessionLimitMin <= 1440`, `0 <= dailyLimitMin <= 1440`, `-1 <= remainingSec <= 86400`, `0 <= usedSec <= 86400`, `1 <= label.length <= 80`을 만족한다. |
| `mergeApps(existing, incoming, pushLocal)` | **불변 조건 (`PBT-03`)** | 결과 길이는 항상 `<= 250`이고, 결과 내 `packageName`은 모두 유일하며, 모든 항목의 `usedSec`/`remainingSec`는 `incoming`에서 온다. |
| `mergeApps(existing, incoming, false)` | **불변 조건 (`PBT-03`)** | `pushLocal === false`일 때 기존 서버 정책에 있던 패키지의 `allowed`/`sessionLimitMin`/`dailyLimitMin`/`bgAudio`는 절대 `incoming`으로 덮어쓰이지 않는다. |
| `safeEqual(a, b)` | **불변 조건 (`PBT-03`)** | 모든 문자열 쌍 `(a, b)`에 대해 `safeEqual(a, b) === (String(a) === String(b))` 및 교환 법칙 `safeEqual(a, b) === safeEqual(b, a)`. |
| `redactSensitive(obj)` | **불변 조건 (`PBT-03`)** | 임의의 중첩 객체에서 `pairingCode`, `pin`, `authorization`, `token` 키의 원문 문자열(길이 >= 4)은 마스킹 후 JSON 문자열에 절대 나타나지 않는다. |
| `InMemoryRateLimitStore` | **상태 기반 속성 (`PBT-06`)** | 임의의 `(recordFailure, isLocked, reset, advanceTime)` 명령 시퀀스에서, 윈도우 내 실패 횟수가 `>= 10`일 때 정확히 `locked === true`이며 윈도우 만료 또는 `reset` 직후 `locked === false`가 된다(단순 참조 모델과 매 단계 일치). |
