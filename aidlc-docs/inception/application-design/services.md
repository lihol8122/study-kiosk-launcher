# 서비스 및 오케스트레이션 (Services)

## 1. AdminWeb API Service (`admin-web`)
- **책임**: 학습 기기 동기화(`/api/device/sync`), 관리자 앱 CRUD/명령 큐잉(`/api/admin/*`), 웹 대시보드 설정(`/api/config`) 및 계정 귀속(`/api/admin/claim`), 상태 점검(`/healthz`, `/readyz`).
- **오케스트레이션 흐름**:
  `Request` → `securityHeadersMiddleware` → `requestContextMiddleware(requestId)` → `express.json(256kb)` → `RateLimiter` 사전 검사 → `Validators` 입력 검증 → `Firestore` 읽기/쓰기(트랜잭션 또는 병합) → 구조화 감사 로그 출력 → `Response` (예외 시 `errorHandlerMiddleware`로 fail-closed 500 반환).

## 2. Kiosk Runtime Orchestration (`app`)
- **책임**: `MainActivity`가 `KioskManager`, `CloudSyncManager`, `AdminMenuController`, `RemoteCommandExecutor`를 조율한다.
- **오케스트레이션 흐름**:
  - 로컬 인증: `AdminMenuController` → `KioskManager.verifyPin()` → `PinHasher.verifyPin()` → 레거시 해시 시 자동 PBKDF2 업그레이드.
  - 클라우드 동기화: `MainActivity` → `CloudSyncManager.syncNow()` → `TimePolicyCalculator.computeSyncBackoffMs()` 기반 재시도 제어 → 수신 명령을 `RemoteCommandParser.parse()` → `RemoteCommandExecutor.execute()`로 전달.

## 3. Remote Admin Orchestration (`admin-app`)
- **책임**: `MainActivity`가 `AdminPrefsStore`, `AdminDialogs`, `AdminInputValidator`, `AdminApiClient`를 조율한다.
- **오케스트레이션 흐름**:
  사용자 입력 → `AdminInputValidator` 사전 검증(HTTPS·ID·PIN·시간) → `AdminApiClient` HTTPS 호출(8s/10s 타임아웃) → UI 상태 갱신 및 오류 시 `KioskLogger` 기록 + 안전 토스트 안내.
