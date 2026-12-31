# 테스트 안티패턴 (Kotlin · JUnit 예시, 다른 언어도 같은 기준)

- 사용: tdd-red (작성), tdd-green (테스트 이상 보고 판단), tdd-refactor (리뷰 관점)
- 출처: Matt Pocock `tdd` (동어반복 · 구현 결합), Superpowers `test-driven-development` (change detector · mock 단언) 를 축약한 실습자료의 목록을 일반 프로젝트용으로 고친 것

## 1. 동어반복 (기대값을 코드처럼 계산)

```kotlin
// ❌ 구현과 같은 식 → 식이 틀려도 통과
assertEquals(report.totalMin / report.nights, report.avgMin)
// ✅ 판정표의 숫자 그대로 (400분 + 500분, 밤 2개)
assertEquals(450, report.avgMin)
```

- 요구사항 · NFR 문서의 값 (timeout · 재시도 횟수) 도 같음: `1 + Config.RETRIES` 처럼 상수와 비교하면 값을 바꿔도 통과 → 문서의 숫자로 (`assertEquals(3, tries)`)

## 2. 구현 결합 (내부를 들여다보는 검증)

```kotlin
// ❌ 직접 만든 클래스의 내부 함수를 mock, private 이름에 기댐
every { detector.isQuiet(any()) } returns true
// ✅ 공개 진입점에 시각을 주입하고 결과 확인 (UTC 13:00 = 한국 22:00)
val clock = Clock.fixed(Instant.parse("2026-12-14T13:00:00Z"), ZoneId.of("Asia/Seoul"))
assertEquals(Result.QUIET, Reminder(clock).send(user))
```

- 예외: 업무 규칙 · NFR 문서에 seam 으로 적힌 함수는 직접 호출 가능
- 예외: NFR 측정 방법으로 문서에 적힌 계측 (호출 수 세기, 기록 내용 확인)

## 3. Change detector (값 · 문구만 고정)

```kotlin
// ❌ 설정값을 그대로 다시 확인 → 규칙을 잡지 못함
assertEquals(2, Config.RETRIES)
// ✅ 규칙이 드러나는 경계 동작 확인 (21:59 = 보냄, 22:00 = 방해 금지)
assertEquals(Result.SENT, reminderAt("2026-12-14T12:59:00Z").send(user))
assertEquals(Result.QUIET, reminderAt("2026-12-14T13:00:00Z").send(user))
```

## 4. Mock 단언 (mock 이 불렸는지만 확인)

```kotlin
// ❌ 호출 여부만 확인 → 결과가 틀려도 통과
verify { api.post(any()) }
// ✅ 결과 (반환값 · 저장된 기록) 확인, mock · fake 는 외부 경계 (네트워크 · 대기 · 현재 시각 · OS) 만
assertEquals(SendResult(status = "error", tries = 3), result)
```

## 5. RED 불인정 실패

| 실패 | 원인 | 처리 |
| --- | --- | --- |
| 테스트 컴파일 오류 · 없는 이름 | 문서에 없는 이름 사용, 껍데기 누락 | 문서 · 계획의 이름 확인, 없으면 사람에게 질문. 승인된 seam 이면 껍데기 추가 |
| 준비 오류 (fixture · fake · 테스트 설정) | 기존 테스트 형식과 다름 | 기존 테스트 형식 따르기 |
| (참고) 껍데기의 미구현 예외 | 아직 구현 전 | RED 인정 ✅ |
| (참고) 구현 안 예외 | 제품 결함 (0 나누기 등) | RED 인정 ✅ |
| 처음부터 통과 | 이미 맞는 동작 · 약한 단언 | 회귀 보호 표시 또는 기대값 재확인 |
