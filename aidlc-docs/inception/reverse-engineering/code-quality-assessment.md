# 코드 품질 평가 (Code Quality Assessment)

## 테스트 커버리지
- **전체**: None (0% — 테스트 스위트 미구축)
- **단위 테스트**: 없음 (`app/`, `admin-app/`, `admin-web/` 모두 단위 테스트 파일 없음)
- **통합 테스트**: 없음 (API 엔드포인트 및 Firestore 규칙 에뮬레이터 테스트 없음)

## 코드 품질 지표
- **린트**: Not configured (ESLint, Checkstyle, SpotBugs, Android Lint 설정 없음)
- **코드 스타일**: Consistent (Java 8 및 CommonJS/ESM 일관된 포맷 유지, 핵심 보안/동시성 의도에 대한 영문 주석 양호)
- **문서화**: Fair (`README.md`, `firebase-blueprint.json`, `firestore.rules` 상단 데이터 모델 주석이 잘 정리되어 있으나, 빌드/운영 문서 및 코드 테스트 가이드 부재)

## 기술 부채
1. **거대 단일 클래스/파일 집중**:
   - `app/src/main/java/com/study/kiosklauncher/MainActivity.java` (1,567줄): 홈 UI, 드래그 정렬, 관리자 다이얼로그, 타이머 설정 UI, 원격 메시지 오버레이/알림, 클라우드 동기화 콜백이 한 파일에 혼재.
   - `admin-web/public/index.html` (824줄): HTML, CSS, Firebase 비즈니스 로직이 단일 파일에 결합.
   - `admin-app/app/src/main/java/com/study/kioskadmin/MainActivity.java` (783줄): UI 렌더링, 다이얼로그, HTTP 클라이언트가 단일 Activity에 집중.
2. **자동화 테스트 및 CI/CD 부재**:
   - `KioskManager`의 시간 계산/취침 시간 판정/PIN 백오프, `server.js`의 `sanitizeApp`/병합/스로틀링 로직에 대한 자동 회귀 테스트가 없다.
   - GitHub Actions 등 CI 빌드/검증 파이프라인이 없다.
3. **보안·운영 개선 여지**:
   - `signing/kiosklauncher.keystore`, `signing/kioskadmin.keystore` 및 고정 패스워드(`android`)가 저장소와 빌드 스크립트에 포함되어 있음.
   - `KioskManager.sha256()`가 솔트(salt) 없는 단일 SHA-256 해시를 사용함 (로컬 지수 백오프가 보완하고 있으나, 오프라인 SharedPreferences 추출 시 취약).
   - `admin-web/server.js`의 브루트포스 스로틀링(`authFailures`, `createCounts`)이 단일 인스턴스 메모리(`Map`) 기반이어서 Cloud Run 다중 인스턴스 확장 또는 재시작 시 상태가 공유/유지되지 않음.
   - `build_apk.sh` / `admin-app/build_apk.sh`가 `versionCode 1` / `versionName "1.0.0"` 하드코딩 및 Linux/Bash 전용 경로(`/opt/android-sdk`)를 기본값으로 사용.
4. **예외 무시 패턴**:
   - Android Java 코드 전반에 `catch (Exception ignored) {}`가 다수 존재해 현장 장애 진단(로그 추적)이 어렵다.

## 패턴과 안티 패턴
- **좋은 패턴**:
  - **최소 의존성 설계**: `app/`과 `admin-app/`이 서드파티 라이브러리 없이 순수 Android SDK만으로 빌드되어 APK 크기가 작고 의존성 취약점 표면이 극소화됨.
  - **방어적 동기화 설계**: `CloudSyncManager`의 `local_policy_seq` / `pushLocal`로 로컬-원격 정책 덮어쓰기 경합을 방지하고, `commandNonce` 선기록으로 잘못된 원격 명령의 무한 재시도를 차단함.
  - **보안 경계 준수**: `server.js`의 `safeEqual`(상수 시간 비교), `sanitizeApp` 입력 정제, `IP|deviceId` 단위 스로틀링, `firestore.rules`의 `ownerId`/`pairingCode` 불변성 및 엄격한 스키마 검증, `PinResetReceiver`의 `DUMP` 권한 제한.
  - **부분 업데이트**: `admin-app`의 `stateLoaded` 가드와 변경 필드만 전송하는 `sendUpdate`로 미로딩 기본값 덮어쓰기 방지.
- **안티 패턴**:
  - **God Activity**: `app/.../MainActivity.java`(1,567줄) 및 `admin-app/.../MainActivity.java`(783줄)에 프레젠테이션·상태·네트워크·오버레이 로직이 과도하게 집중됨.
  - **무음 예외 삼킴 (Swallowed Exceptions)**: `KioskManager.java`, `TimerReceiver.java`, `TimerOverlayService.java` 등에서 로깅 없는 `catch (Exception ignored)` 사용.
  - **저장소 내 서명 키 및 하드코딩 URL**: `signing/*.keystore` 커밋 및 `DEFAULT_SERVER_URL` 소스 하드코딩(`CloudSyncManager.java`, `admin-app/.../MainActivity.java`).
