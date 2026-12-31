# Unit 2 Code Generation Plan (`unit-2-app`)

- [x] Step 1: `PinHasher.java`, `TimePolicyCalculator.java`, `RemoteCommandParser.java` 순수 Java 8 모듈 생성 (`US-01`, `US-06`, `US-07`, `AC-01-1~3`, `AC-07-1~2`)
- [x] Step 2: `KioskLogger.java` 생성 및 `KioskManager.java`, `CloudSyncManager.java`, `TimerReceiver.java`, `TimerOverlayService.java` 보안·로깅·타임아웃·백오프·URL 외부화 적용 (`US-01`, `US-05`, `US-06`, `AC-05-2`, `AC-06-1~3`)
- [x] Step 3: `MainActivity.java`에서 `AdminMenuController.java` 및 `RemoteCommandExecutor.java` 분리 (`US-07`, `AC-07-1`)
- [x] Step 4: `app/src/main/res/values/strings.xml`에 `default_server_url` 추가 (`US-05`, `AC-05-2`)
- [x] Step 5: `app/test/` JVM 예시 기반 단위 테스트 및 PBT 테스트(`SimplePbt`, `AppDomainUnitTest`, `AppDomainPbtTest`) 생성 및 실행 (`PBT-01`~`PBT-10`, `AC-07-2`)
