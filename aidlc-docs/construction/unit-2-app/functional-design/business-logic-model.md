# Unit 2 Functional Design (`unit-2-app`)

## 1. 비즈니스 규칙 및 로직 모델
- **`PinHasher` (`US-01`, `AC-01-1~3`)**:
  - 신규 PIN 해시: 16바이트 `SecureRandom` 솔트 + `PBKDF2WithHmacSHA256` (100,000회 반복, 256비트 키) → `"pbkdf2_sha256$100000$<saltHex>$<hashHex>"`.
  - 검증: 저장 해시가 `pbkdf2_sha256$` 접두사면 솔트·반복 횟수·해시를 파싱해 상수 시간(`MessageDigest.isEqual`) 비교(`needsUpgrade = false`).
  - 레거시 호환: 저장 해시가 64자리 hex(무솔트 SHA-256)면 상수 시간 비교 후 일치 시 `VerifyResult(valid=true, needsUpgrade=true)` 반환 → `KioskManager.verifyPin()`이 즉시 PBKDF2로 재해싱 저장.
- **`TimePolicyCalculator` (`US-06`, `US-07`, `AC-06-3`, `AC-07-2`)**:
  - `computeEffectiveLaunchMs(sessionLimitMin, dailyLimitMin, remainingDailyMs)`: 1회 제한과 일일 남은 시간 중 최소값 반환(둘 다 0이면 `Long.MAX_VALUE`).
  - `isInBedtimeWindow(enabled, startHhmm, endHhmm, nowMinuteOfDay)`: 자정 미넘김(`start < end`)과 자정 넘김(`start > end`) 모두 처리, `start == end` 또는 비유효 형식이면 `false`.
  - `computeSyncBackoffMs(consecutiveFailures)`: `failures <= 0`이면 `20_000 ms`, 실패 시 `min(300_000 ms, 20_000 * 2^min(failures, 4))`.
  - `isAllowedServerUrl(url)`: `https://` 스킴과 비어있지 않은 호스트 필수, 공백/제어문자 금지.
- **`RemoteCommandParser` (`US-07`, `AC-07-2`)**:
  - 허용 명령: `home`, `locate`, `extend:<pkg>:<1..1440>`, `reset:<pkg>`, `toast:<1..180자>`, `setpin:<4..16자 숫자>`. 그 외 `valid = false`.

## 2. 테스트 가능한 속성 (Testable Properties — `PBT-01`)

| 대상 클래스 | 속성 분류 | 불변 조건 / 명세 |
|---|---|---|
| `PinHasher` | **왕복 / 검증 (`PBT-02`, `PBT-03`)** | 임의의 4~16자 PIN `p`에 대해 `verifyPin(p, hashPin(p)).valid == true && !needsUpgrade`, 그리고 `q != p`이면 `verifyPin(q, hashPin(p)).valid == false`. 동일 `p`를 두 번 해싱하면 서로 다른 솔트 문자열이 생성된다. |
| `PinHasher` (레거시) | **마이그레이션 불변 (`PBT-03`)** | 임의의 PIN `p`에 대해 `verifyPin(p, legacySha256(p))`는 `valid == true && needsUpgrade == true`를 반환한다. |
| `TimePolicyCalculator.computeEffectiveLaunchMs` | **불변 조건 (`PBT-03`)** | `sessionMin > 0`이면 결과 `<= sessionMin * 60_000L`, `dailyMin > 0`이면 결과 `<= max(0, remainingDailyMs)`, 항상 결과 `>= 0`. |
| `TimePolicyCalculator.isInBedtimeWindow` | **보수(Complement) 불변 (`PBT-03`)** | `start != end`인 유효한 시각 쌍 `(s, e)`에 대해 임의의 시각 `t`에서 `isInBedtimeWindow(true, s, e, t) == !isInBedtimeWindow(true, e, s, t)`. |
| `TimePolicyCalculator.computeSyncBackoffMs` | **단조 증가 & 범위 불변 (`PBT-03`)** | 모든 `n >= 0`에 대해 `20_000 <= backoff(n) <= 300_000` 및 `backoff(n) <= backoff(n + 1)`. |
| `RemoteCommandParser.parse` | **왕복 (`PBT-02`)** | 유효한 `(pkg, min)`으로 생성한 `"extend:" + pkg + ":" + min`을 파싱하면 `valid == true`, `packageName.equals(pkg)`, `minutes == min`. |
