# Unit 3 Code Generation Plan (`unit-3-admin-app`)

- [x] Step 1: `AdminInputValidator.java` 순수 Java 8 모듈 생성 (`US-05`, `US-08`, `AC-05-2`, `AC-08-2`)
- [x] Step 2: `AdminLogger.java`, `AdminPrefsStore.java`, `AdminApiClient.java`, `AdminDialogs.java` 분리 생성 및 `strings.xml` URL 외부화 (`US-05`, `US-06`, `US-08`, `AC-06-1`, `AC-06-2`, `AC-08-1`)
- [x] Step 3: `admin-app/.../MainActivity.java` 리팩터링 (오케스트레이터 역할, 무음 예외 제거) (`US-08`, `AC-08-1`)
- [x] Step 4: `admin-app/test/com/study/kioskadmin/AdminInputValidatorTest.java` 예시 기반 단위 테스트 + PBT 구현 및 실행 (`PBT-01`~`PBT-10`, `AC-08-2`)
