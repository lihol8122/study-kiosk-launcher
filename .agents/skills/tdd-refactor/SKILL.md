---
name: tdd-refactor
description: TDD 3단계 (REFACTOR). GREEN 상태에서 동작을 바꾸지 않고 중복 · 흩어진 규칙을 정리할 때 사용. "/tdd-refactor <unit>", "리팩토링", Code Generation 계획의 Refactor Step 에 사용. 새 기능 · 버그 수정 (→ tdd-green), 테스트 작성 (→ tdd-red) 에는 사용하지 않음.
---

# TDD REFACTOR: 동작은 그대로, 구조만 정리

- 세션: GREEN 을 끝낸 구현 세션 그대로
- 인자: Unit 이름 (tdd-red 에서 고정한 이름)
- 기준: 테스트가 곧 동작 명세 → 테스트 변경 0, 결과 동일
- 변경 확인 · 되돌리기는 git 이 아니라 스냅샷으로 함
- `<python>` · `<snapshot>` · `<test>` 는 `../tdd-red/SKILL.md` 의 "이 프로젝트의 값" 과 같음 (`<snapshot>` = `<python> .agents/skills/tdd-red/tdd_snapshot.py`, 실행 위치 = 프로젝트 루트)
- `<lint>` = 프로젝트에 정적 검사 명령이 있으면 그것, 없으면 생략

## 검증 명령 (변경 1건마다 직접 실행)

1. `<lint>` (있을 때)
2. `<test>` (이 모듈의 테스트 전체)

## 시작 확인

1. 검증 명령 통과 (GREEN, 남은 실패 = 아직 만들지 않은 다른 Unit 의 테스트뿐) 인지 → 그 밖의 실패가 있으면 중단 (tdd-green 으로 돌아가기)
2. `<snapshot> check <unit>` → 종료 코드 0 (테스트가 RED 고정본과 같음)
3. GREEN 저장본 확인: `.aidlc-tdd/<unit>/green/` 이 없으면 `<snapshot> save <unit>` 실행
4. 기준 기록: 통과한 테스트 수, 커버리지를 측정하는 프로젝트면 그 수치

## 대상 고르기 (후보 표 → 사람 승인)

- 기준 문서: 업무 규칙 (`business-rules.md` 판정표), NFR 설계, `AGENTS.md` 의 코드 규칙
- 후보 찾는 곳: 이번 Unit 에서 바꾼 파일 (`<snapshot> changed <unit>`)
- 후보 종류
  - 판정표의 값이 코드에 숫자로 흩어진 곳 (예: `12` 시간 · `90` 분이 여러 줄에) → 이름 있는 상수 1곳
  - 한 함수에 규칙 여러 개 (예: 입력 확인 · 조회 · 판정 · 집계가 한 함수) → 규칙 ID 별 함수
  - GREEN 때 급하게 넣은 중복 · 긴 함수 · 의미 없는 이름

| 후보 | 위치 | 이유 (기준 문서) | 동작 변화 위험 |
| --- | --- | --- | --- |
| 밤 기준 12시간 · 낮잠 경계를 상수로 | `SleepWeekly.summarize` | 판정표 BR-01 · BR-03 과 1:1 | 낮음 |

- **사람 승인 대기**, 정리할 것이 없으면 "대상 없음" 으로 보고 후 종료 (정상 결과)

## 절차 (후보 1개씩)

1. 바꾸기 전 범위 선언: 파일 · 함수, 바뀌지 않는 것 (공개 시그니처 · 반환값 · 화면 · 기록 형식)
2. 한 번에 하나만 변경 (이름 바꾸기 · 상수로 옮기기 · 함수 추출 중 1가지)
3. 검증 명령 실행
   - 실패: 바로 되돌리기 (`<snapshot> revert <unit>` = 구현을 마지막 저장본으로), 원인 보고
   - 통과: `<snapshot> save <unit>` 으로 저장본 갱신 (다음 후보의 되돌리기 기준)
4. 다음 후보

## 금지

- 동작 추가 · 수정 (새 반환 필드 · 오류 문구 변경), 버그 발견 시 기록만 하고 tdd-red 로 넘기기
- 테스트 수정 · 추가 (테스트 정리도 이번 단계 범위 밖)
- 승인 안 된 파일 · Unit 밖 코드 정리
- 기존 코드의 이상 동작 정리 → 동작 변화라 별도 요구로 보고
- git 으로 되돌리기 (checkout · stash), 요청 없는 commit

## 완료 확인

1. 검증 명령 통과
2. `<snapshot> check <unit>` → 종료 코드 0 (테스트 변경 없음)
3. 통과한 테스트 수 · 커버리지 = 시작 기록 이상

## 키트 기록 (Code Generation 완료 처리, 사람이 결과를 승인한 뒤)

- 정리할 것이 없어 "대상 없음" 으로 끝나도 아래 3개는 함
1. `aidlc-docs/construction/<unit>/code/code-summary.md` 작성 (코드는 워크스페이스에 있고, 이 문서는 요약만)
   - 제목 `# <unit> · 코드 요약`
   - 표 `| 파일 | 내용 | 규칙 |`: 이번 Unit 에서 만든 · 고친 파일 (`<snapshot> changed <unit>`) 마다 1행 (함수 · 상수 이름, 규칙 ID), 테스트 파일 행 = `(RED 고정)` + 개수 · 규칙별 개수
   - 불릿 `TDD 기록`: RED 테스트 수 · 실패 종류 → GREEN → REFACTOR 후보 (또는 대상 없음), `tdd_snapshot.py check <unit>` 종료 코드
   - 불릿 `바꾸지 않은 것`: 건드리지 않기로 한 파일 · 다른 Unit 파일
2. `aidlc-docs/aidlc-state.md` 갱신
   - Stage Progress 의 이 Unit Code Generation 항목을 완료 (`- [x] Code Generation (<unit>)`) 로 표시
   - `**Current Stage**` = 다음 stage: 남은 Unit 이 있으면 그 Unit 의 첫 construction stage, 모두 끝났으면 `CONSTRUCTION - Build and Test`
3. `aidlc-docs/audit.md` 끝에 추가 (기존 내용은 고치지 않음)

   ```markdown

   ---

   ## Code Generation (<unit>) - REFACTOR · Result Approval
   **Timestamp**: <ISO 8601, 예 2026-12-08T10:10:00+09:00>
   **AI Prompt**: "<사람에게 한 질문>"
   **User Response**: "<사람 답 그대로>"
   **Status**: Approved
   **Context**: <파일 · 테스트 수 · 스냅샷 명령 결과 1줄>
   ```

## (선택) 독립 리뷰 관점

- 새 세션에 업무 규칙 · 수용 기준 · 바뀐 파일 목록 (`<snapshot> changed <unit>`) 만 전달 → 아래 확인
  - 테스트가 규칙을 잡는가 (`../tdd-red/test-antipatterns.md` 1 ~ 4)
  - 구현이 테스트 입력에만 맞춘 하드코딩인가
  - 판정표와 코드 상수 · 함수가 1:1 인가

## 완료 보고

- 정리한 후보 · 건너뛴 후보 (이유), 테스트 수 · 커버리지 전후, 테스트 변경 확인 결과 (종료 코드)
- 키트 기록: `code-summary.md` 경로, `aidlc-state.md` 의 다음 stage, `audit.md` 에 추가한 항목 제목
- 다음 단계: 남은 Unit 이 있으면 그 Unit 의 다음 stage, 모두 끝났으면 Build and Test (`.agents/skills/aidlc-construction-build-and-test/SKILL.md`)
