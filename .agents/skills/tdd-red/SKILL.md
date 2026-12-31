---
name: tdd-red
description: TDD 1단계 (RED). 설계 문서 (요구사항 · 업무 규칙 · NFR) 만 보고 실패하는 테스트를 작성하고, 사람 판정 후 테스트를 스냅샷으로 고정할 때 사용. "/tdd-red <unit>", "RED 테스트 작성", "TDD 로 진행", Code Generation 계획의 테스트 작성 Step 에 사용. 구현 · 버그 수정 (→ tdd-green), 구조 정리 (→ tdd-refactor) 에는 사용하지 않음.
---

# TDD RED: 설계 문서로 실패 테스트 작성

- 세션: 테스트 작성 전용 세션 (구현 세션과 분리 권장)
- 인자: Unit 이름 (`aidlc-docs/inception/application-design/unit-of-work.md` 의 이름, Unit 을 나누지 않은 프로젝트는 기능을 가리키는 짧은 영문 이름 1개)
- 공통 기준: `test-antipatterns.md` (같은 폴더, tdd-green · tdd-refactor 도 참조)
- 테스트 고정 · 변경 확인 · 되돌리기는 git 이 아니라 `tdd_snapshot.py` (같은 폴더) 로 함
- 실행 위치: 프로젝트 루트

## 이 프로젝트의 값 (처음에 정하고 사람에게 확인)

| 기호 | 뜻 | 찾는 곳 · 예 |
| --- | --- | --- |
| `<python>` | 스냅샷을 돌릴 Python | `python`, 없으면 `python3` |
| `<snapshot>` | `<python> .agents/skills/tdd-red/tdd_snapshot.py` | |
| `<test>` | 테스트 실행 명령 | `AGENTS.md` 의 테스트 명령, Code Generation 계획, `aidlc-docs/construction/build-and-test/`. 예: Android `./gradlew :app:testDebugUnitTest` (Windows `gradlew.bat`), `pytest -q`, `npm test` |
| `<tests>` | 테스트 경로 (폴더 · 파일, 여러 개 가능) | 예: Android `app/src/test`, Python `tests` |
| `<src>` | 구현 경로 (폴더 · 파일, 여러 개 가능) | 예: Android `app/src/main`, Python `src` |

- 문서에서 찾지 못한 값은 지어내지 말고 사람에게 질문
- Android: 기기 없이 도는 JVM 단위 테스트 (`src/test`) 를 기본으로 함. 기기 · 에뮬레이터가 필요한 계측 테스트 (`src/androidTest`) 는 계획에 적혀 있을 때만
- 여러 모듈을 건드리는 Unit 이면 `<tests>` · `<src>` 에 모듈마다 적음 (예: `app/src/test wear/src/test`)

## 입력 (이것만 읽기)

- 있는 것만 읽음 (건너뛴 stage 의 문서는 없음)
  - `aidlc-docs/construction/<unit>/functional-design/business-rules.md` (판정표)
  - `aidlc-docs/construction/<unit>/nfr-requirements/nfr-requirements.md` (수치 · 측정 방법)
  - `aidlc-docs/construction/plans/<unit>-code-generation-plan.md` (테스트 파일 · 대상 파일)
  - `aidlc-docs/inception/requirements/requirements.md`, user stories 의 수용 기준
- 테스트 준비물: 기존 테스트의 형식 (이름 · fixture · fake 를 만드는 방식), 테스트 설정 파일
- ⛔ 읽기 금지: 이번 Unit 이 만들 · 고칠 구현 코드의 본문
  - 문서에 없는 이름 · 인자 · 외부 경계만 시그니처로 확인 (본문은 보지 않음)
    - 예: Kotlin `grep -rnE "^\s*(class|interface|object|fun|suspend fun) " <src>`, Java `grep -rnE "(class|interface) \w+|public .*\(" <src>`, Python `grep -rn "^def \|^class " <src>`
  - 그래도 모르면 지어내지 말고 사람에게 질문

## 절차

1. 테스트 경계 (seam) 표 작성 → **사람 승인 대기** (위 "이 프로젝트의 값" 도 함께 확인받음)
   - 열: 규칙 ID · seam (공개 함수 · 클래스 · API 경로) · 입력 · 기대값 · 테스트 파일
   - seam 은 공개 인터페이스만 (문서에 적힌 함수 · 클래스, 화면이나 API 가 부르는 진입점)
   - 판정표 1행 = 테스트 1개 (경계값은 매개변수 테스트 1개로 묶기). 판정표가 없으면 요구사항 · 수용 기준 1개 = 테스트 1개 이상
   - 시각 · 난수 · 센서 · 네트워크처럼 실행할 때마다 달라지는 것은 테스트가 값을 주입 (예: `Clock`, fake 저장소)
2. 승인된 표대로 테스트 작성 (파일 = 계획에 적힌 테스트 파일, 기존 테스트는 고치지 않음)
   - 이름 = 동작 문장 (예: `quietHours_startsAt22_inclusive`)
   - 첫 줄 주석 = 잡는 규칙: `// BR-01: 방해 금지 = 현지 22:00 포함 ~ 07:00 제외`
   - 기대값 = 문서의 숫자 · 상태 그대로 (리터럴), 코드처럼 계산하지 않기. 설정 상수와 비교하지 않음 (값이 바뀌어도 통과해 수치를 지키지 못함)
   - mock · fake 는 외부 경계만 (네트워크 · 시각 · 저장소 · OS/프레임워크), 직접 만든 클래스는 mock 금지
   - 컴파일 언어 (Kotlin · Java 등) 에서 새 타입 · 함수가 없어 테스트가 컴파일되지 않을 때만: 승인된 seam 표의 시그니처대로 **본문 없는 껍데기** 를 `<src>` 에 만듦 (본문 = `TODO()` · `throw UnsupportedOperationException()`, 로직 · 기본값 반환 금지). 만든 껍데기 파일은 보고에 적음
3. `<test>` 로 새 테스트만 실행 (예: Gradle `--tests "<패키지>.<클래스>"`) → 실패 사유 표 출력
   - 이 단계는 실패가 정상 (RED) → 전체 통과 · 커버리지 기준은 여기서 따지지 않음

   | 테스트 | 결과 | 실패 종류 | RED 인정 |
   | --- | --- | --- | --- |
   | `quietHours_...` | FAILED | AssertionError (quiet 기대, sent) | ✅ |
   | `weekly_...` | FAILED | NotImplementedError (껍데기) | ✅ |
   | `retry_...` | ERROR | 테스트 컴파일 오류 | ❌ 테스트 수정 필요 |

4. RED 판정
   - ✅ 인정: 기대값 비교 실패, 껍데기의 미구현 예외, 구현 안에서 난 예외 (제품 결함)
   - ❌ 불인정: 테스트 쪽 컴파일 오류 · 없는 이름 · 준비 (fixture · fake) 오류 → 테스트를 고쳐 다시 3
   - 처음부터 통과하는 테스트: 회귀 보호용이면 표에 "보호" 로 표시, 아니면 기대값 재확인
5. **사람 판정 대기** ("RED 확인" 응답 전까지 고정 금지)
6. 테스트 고정 (스냅샷)
   - `<snapshot> lock <unit> --tests <tests> --src <src>`
   - 결과: `.aidlc-tdd/<unit>/red/` 에 테스트 · 구현 복사, 경로 기억 → 이후 단계는 `<snapshot> check <unit>` 처럼 Unit 이름만 줌
   - 고정 뒤 테스트를 고쳐야 하면 이 세션에서 고친 뒤 3 ~ 6 다시 (`<snapshot> lock <unit>` 을 다시 실행하면 덮어씀)
7. 키트 기록 (`aidlc-docs/audit.md` 끝에 추가, 기존 내용은 고치지 않음)

   ```markdown

   ---

   ## Code Generation (<unit>) - RED
   **Timestamp**: <ISO 8601, 예 2026-12-08T10:10:00+09:00>
   **AI Prompt**: "<사람에게 한 질문>"
   **User Response**: "<사람 답 그대로>"
   **Status**: Approved
   **Context**: <파일 · 테스트 수 · 스냅샷 명령 결과 1줄>
   ```

   - `aidlc-state.md` 는 아직 고치지 않음 (Code Generation 완료 표시는 tdd-refactor 끝에서)

## 금지

- 구현 로직 작성 · 구현 본문 열람 (껍데기 예외만 허용), 테스트 skip · ignore · 비활성화
- 기존 테스트 · `aidlc-docs/` 의 설계 문서 수정
- 커버리지만 올리려는 테스트 (잡는 규칙 없는 테스트)
- 한 테스트에 규칙 여러 개 섞기
- git 으로 고정 · 되돌리기 (commit · checkout · stash), 요청 없는 commit

## 완료 보고

- seam 표 (승인본), RED 판정 표, 만든 껍데기 파일, 고정 결과 (lock 출력 1줄), `audit.md` 에 추가한 항목 제목
- 다음 단계: 새 세션에서 tdd-green (`.agents/skills/tdd-green/SKILL.md`) 을 같은 `<unit>` 으로 진행
