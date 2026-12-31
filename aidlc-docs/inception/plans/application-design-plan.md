# Application Design 계획 (Application Design Plan)

> 사용자 위임 지시에 따라 권장안을 적용하여 진행합니다.

## 설계 질문 및 결정
### Question 1: Android 순수 Java 로직 분리 전략
A) `app/` 및 `admin-app/`의 핵심 계산·검증·암호화 로직(`PinHasher`, `TimePolicyCalculator`, `RemoteCommandParser`, `AdminInputValidator`)을 Android 프레임워크(`android.*`) 비의존 순수 Java 8 클래스로 분리하여 JVM에서 직접 단위/PBT 테스트 실행 (권장)

B) Robolectric/Gradle 도입

X) Other

[Answer]: A

### Question 2: `admin-web` 백엔드 테스트 주입 구조
A) `createApp({ db, auth, rateLimiter, config, logger })` 팩토리 패턴으로 Express 앱을 구성하고 `server.js`는 환경 조립 및 기동/종료만 담당 (권장)

B) `server.js` 단일 파일 유지

X) Other

[Answer]: A

## 실행 체크리스트
- [x] `aidlc-docs/inception/application-design/components.md` 생성
- [x] `aidlc-docs/inception/application-design/component-methods.md` 생성
- [x] `aidlc-docs/inception/application-design/services.md` 생성
- [x] `aidlc-docs/inception/application-design/component-dependency.md` 생성
- [x] `aidlc-docs/inception/application-design/application-design.md` 통합 문서 생성
- [x] `AD-1`, `AD-2`, `AD-3` 자가 점검 완료
