# Unit 3 Functional Design (`unit-3-admin-app`)

## 1. 비즈니스 규칙 및 로직 모델
- **`AdminInputValidator` (`US-05`, `US-08`, `AC-05-2`, `AC-08-2`)**:
  - `isValidDeviceId(value)`: `^[A-Z0-9-]{4,32}$` (대문자 정규화 후)
  - `isValidPairingCode(value)`: `^[A-Z0-9]{4,16}$`
  - `isValidHttpsUrl(value)`: `https://` 스킴 필수, 비어있지 않은 호스트, 공백/제어문자 금지, 최대 512자 (`SECURITY-01`)
  - `normalizeServerUrl(value, defaultUrl)`: 비어 있으면 `defaultUrl`, 후행 슬래시 제거, 비-HTTPS면 `null` 반환
  - `isValidHhmm(value)`: `^([01]?\d|2[0-3]):[0-5]\d$`
  - `isValidPin(value)`: 4~16자리 숫자 (`^[0-9]{4,16}$`)
- **`AdminApiClient` (`US-06`, `US-08`, `AC-06-2`, `AC-08-1`)**:
  - `https://` 검증 후 연결 타임아웃 8,000 ms, 읽기 타임아웃 10,000 ms, `finally`에서 `conn.disconnect()` 보장.
- **`AdminPrefsStore` / `AdminDialogs` / `AdminLogger`**:
  - `MainActivity.java`(783줄)에서 영속화·다이얼로그·HTTP·로깅 책임을 분리하고 무음 예외 삼킴 0건 달성.

## 2. 테스트 가능한 속성 (Testable Properties — `PBT-01`)
| 대상 함수 | 속성 분류 | 불변 조건 |
|---|---|---|
| `normalizeServerUrl(url, def)` | **멱등성 (`PBT-04`)** | 유효 HTTPS URL `u`에 대해 `normalizeServerUrl(normalizeServerUrl(u, def), def).equals(normalizeServerUrl(u, def))` 및 결과는 `/`로 끝나지 않는다. |
| `isValidHttpsUrl(url)` | **불변 조건 (`PBT-03`)** | `http://`로 시작하는 임의의 문자열에 대해 항상 `false`. |
| `isValidDeviceId` / `isValidPairingCode` / `isValidPin` / `isValidHhmm` | **불변 조건 (`PBT-03`)** | 도메인 생성기로 만든 유효 입력은 항상 `true`, 범위 밖 길이·금지 문자는 항상 `false`. |
