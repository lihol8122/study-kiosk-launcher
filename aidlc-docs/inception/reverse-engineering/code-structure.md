# 코드 구조 (Code Structure)

## 빌드 시스템
- **유형**:
  - Android 앱(`app/`, `admin-app/`): Gradle 없는 커스텀 Bash CLI 빌드 파이프라인 (`aapt2` → `javac --release 8` → `d8` → `zip` → `zipalign` → `apksigner`)
  - 웹/백엔드(`admin-web/`): Node.js (`package.json`, `bun.lock`)
- **설정**:
  - `build_apk.sh`: `app/`을 `dist/StudyKioskLauncher-v1.0.0.apk`로 빌드 (minSdk 23, targetSdk 34, Android Build Tools 35.0.0, `signing/kiosklauncher.keystore`)
  - `admin-app/build_apk.sh`: `admin-app/`을 `admin-app/dist/StudyKioskAdmin-v1.0.0.apk`로 빌드 (minSdk 23, targetSdk 34, `signing/kioskadmin.keystore`)
  - `admin-web/package.json`: `npm start` → `node server.js`

## 주요 클래스/모듈

### Mermaid 클래스/모듈 도식
```mermaid
classDiagram
    class MainActivity_Launcher {
        +onCreate()
        +onResume()
        -launchApp()
        -showAdminPinDialog()
        -showAdminMenuDialog()
        -syncWithCloud()
    }
    class KioskManager {
        +isDeviceOwner()
        +enableKioskMode()
        +disableKioskMode()
        +applyLinkBlockingPolicy()
        +updateLockTaskWhitelist()
        +verifyPin()
        +getEffectiveLaunchMs()
        +isInBedtimeWindow()
    }
    class CloudSyncManager {
        +syncNow()
        +requestFreshLocation()
        +markLocalPolicyChanged()
        +saveCredentials()
    }
    class TimerReceiver {
        +onReceive()
        +scheduleTimers()
        +cancelTimers()
    }
    class TimerOverlayService {
        +start()
        +stop()
        +onStartCommand()
    }
    class MainActivity_Admin {
        -fetchDevice()
        -sendUpdate()
        -createNewDevice()
        -renderApps()
    }
    class ExpressServer {
        +GET /api/config
        +POST /api/device/sync
        +POST /api/admin/device
        +POST /api/admin/update
        +POST /api/admin/create
        +POST /api/admin/claim
    }

    MainActivity_Launcher --> KioskManager
    MainActivity_Launcher --> CloudSyncManager
    MainActivity_Launcher --> TimerReceiver
    TimerReceiver --> TimerOverlayService
    TimerReceiver --> KioskManager
    CloudSyncManager ..> ExpressServer : HTTPS JSON
    MainActivity_Admin ..> ExpressServer : HTTPS JSON
```

### 텍스트 대안
```text
app (com.study.kiosklauncher):
  MainActivity -> KioskManager, CloudSyncManager, TimerReceiver
  TimerReceiver -> TimerOverlayService, KioskManager
  BootReceiver / PinResetReceiver -> KioskManager
  LinkBlockerActivity (독립 Activity), KioskDeviceAdminReceiver (DeviceAdminReceiver)

admin-app (com.study.kioskadmin):
  MainActivity -> HTTPS JSON -> admin-web/server.js

admin-web (study-kiosk-admin):
  server.js (Express REST API + firebase-admin Firestore 연동)
  public/index.html (Firebase Web SDK SPA 대시보드)
```

### 기존 파일 목록

#### 루트 및 배포 스크립트
- `README.md` - 프로젝트 소개, 주요 기능, 설치 및 PIN 리셋 가이드
- `AGENTS.md` - AI-DLC 작업 규칙 진입점
- `build_apk.sh` - 학습 런처 APK 직접 빌드 및 서명 스크립트
- `install.bat` - Windows용 공용 ADB 설치기 (학습 기기/관리자 폰/전체 설치 선택)
- `install_admin.bat` - Windows용 관리자 APK 전용 ADB 설치기
- `install_s8.bat` - 갤럭시 S8 대상 학습 런처 + 사전 ADB 설치기
- `reset_pin.bat` - ADB 브로드캐스트로 관리자 PIN을 `1234`로 초기화하는 스크립트
- `signing/kiosklauncher.keystore` - 학습 런처 APK 서명 키스토어
- `signing/kioskadmin.keystore` - 관리자 앱 APK 서명 키스토어

#### `app/` (학습 런처 APK - `com.study.kiosklauncher`)
- `app/src/main/AndroidManifest.xml` - 권한, 홈 런처/링크차단 Activity, DeviceAdmin/Boot/PinReset/Timer Receiver, Foreground Service 선언
- `app/src/main/java/com/study/kiosklauncher/MainActivity.java` - 홈 그리드 UI, 드래그 정렬, 테마 전환, 배터리/시계 표시, PIN 인증, 로컬 관리자 메뉴, 원격 동기화 트리거 및 원격 메시지 오버레이/알림 처리 (1,567줄)
- `app/src/main/java/com/study/kiosklauncher/KioskManager.java` - DevicePolicyManager 래퍼, LockTask 화이트리스트, 브라우저 숨김 및 링크 차단, PIN SHA-256 검증 및 지수 백오프 잠금, 앱별 시간 제한/사용량/취침 시간 관리 (666줄)
- `app/src/main/java/com/study/kiosklauncher/CloudSyncManager.java` - 백엔드 `/api/device/sync` HTTP 클라이언트, 로컬/원격 정책 충돌 제어(`local_policy_seq`), 위치 수집, 원격 명령 파싱 (451줄)
- `app/src/main/java/com/study/kiosklauncher/TimerReceiver.java` - `AlarmManager` 기반 30초 경고 및 만료 브로드캐스트 수신, 오디오 정지, 앱 종료 및 홈 복귀 (161줄)
- `app/src/main/java/com/study/kiosklauncher/TimerOverlayService.java` - `SYSTEM_ALERT_WINDOW` 상단 카운트다운 오버레이 포그라운드 서비스 (198줄)
- `app/src/main/java/com/study/kiosklauncher/BootReceiver.java` - 부팅 완료(`BOOT_COMPLETED`) 시 키오스크 활성화 상태면 런처 자동 실행 (19줄)
- `app/src/main/java/com/study/kiosklauncher/KioskDeviceAdminReceiver.java` - Device Owner 등록용 `DeviceAdminReceiver` (20줄)
- `app/src/main/java/com/study/kiosklauncher/LinkBlockerActivity.java` - `http`/`https` 인텐트를 가로채 토스트 후 즉시 종료하는 투명 Activity (15줄)
- `app/src/main/java/com/study/kiosklauncher/PinResetReceiver.java` - `DUMP` 권한(ADB shell)으로 보호된 PIN 초기화/변경 브로드캐스트 리시버 (27줄)
- `app/src/main/res/layout/activity_main.xml`, `item_app_tile.xml` - 메인 런처 및 앱 타일 레이아웃
- `app/src/main/res/drawable/bg_app_tile.xml`, `bg_app_tile_light.xml`, `ic_launcher.xml` - 타일 배경 및 아이콘 리소스
- `app/src/main/res/values/colors.xml`, `strings.xml`, `styles.xml`, `res/xml/device_admin.xml` - 테마/문자열/Device Admin 정책 메타데이터

#### `admin-app/` (원격 관리자 APK - `com.study.kioskadmin`)
- `admin-app/build_apk.sh` - 관리자 APK 직접 빌드 및 서명 스크립트
- `admin-app/app/src/main/AndroidManifest.xml` - 인터넷 권한 및 단일 `MainActivity` 선언
- `admin-app/app/src/main/java/com/study/kioskadmin/MainActivity.java` - 기기 페어링/발급, 상태·위치 조회, 지도 연동, 잠금/링크차단/취침/원격알림/원격PIN/앱별 시간제한 UI 및 HTTP 통신 (783줄)
- `admin-app/app/src/main/res/layout/activity_main.xml` - 관리자 앱 메인 레이아웃
- `admin-app/app/src/main/res/drawable/bg_card.xml`, `ic_launcher.xml` - 카드 배경 및 아이콘
- `admin-app/app/src/main/res/values/colors.xml`, `strings.xml`, `styles.xml` - 리소스 정의

#### `admin-web/` (원격 관리자 웹 및 API 서버)
- `admin-web/package.json`, `admin-web/bun.lock` - Node.js 의존성 및 락파일
- `admin-web/server.js` - Express REST API 서버, 페어링 인증/스로틀링, 앱 목록 정제 및 병합, Firestore 연동 (454줄)
- `admin-web/public/index.html` - Firebase Auth + Firestore 실시간 스냅샷 기반 단일 파일 관리자 웹 대시보드 (824줄)
- `admin-web/firestore.rules` - Firestore `devices/{deviceId}` 보안 및 스키마 검증 규칙 (104줄)
- `admin-web/firebase-blueprint.json` - `DevicePolicy` 엔티티 스키마 문서
- `admin-web/firebase-applet-config.json`, `admin-web/.firebaserc`, `admin-web/.gcloudignore` - Firebase 및 Cloud Run 배포 설정

## 설계 패턴

### Manager / Facade 패턴
- **위치**: `app/src/main/java/com/study/kiosklauncher/KioskManager.java`, `CloudSyncManager.java`
- **목적**: 복잡한 Android `DevicePolicyManager`, `SharedPreferences`, `LocationManager`, `HttpURLConnection` 호출을 캡슐화하여 UI(`MainActivity`)와 분리한다.
- **구현**: `Context.getApplicationContext()`를 보유한 상태 관리 클래스로 구성하고, 동기화 결과는 `SyncListener` 콜백 인터페이스로 전달한다.

### Optimistic Sequence / Last-Write-Intent 패턴 (`pushLocal`)
- **위치**: `CloudSyncManager.java` (`KEY_LOCAL_SEQ`, `KEY_PUSHED_SEQ`), `admin-web/server.js` (`pushLocal`)
- **목적**: 기기 로컬 관리자 메뉴에서 수정한 설정이 20초 주기 서버 동기화 응답에 의해 덮어쓰이는 경쟁 상태(race condition)를 방지한다.
- **구현**: 로컬 정책 변경 시 단조 증가 시퀀스를 올리고, 다음 동기화에 `pushLocal: true`를 포함하며, 요청 중 추가 변경이 발생하면 응답 적용을 건너뛴다.

### Monotonic Nonce 기반 멱등 원격 명령 패턴
- **위치**: `admin-web/server.js` (`commandNonce`, `pendingCommand`), `CloudSyncManager.java` (`KEY_LAST_NONCE`)
- **목적**: 폴링 기반 환경에서 일회성 원격 명령(`extend`, `reset`, `toast`, `home`, `locate`, `setpin`)의 중복 실행 및 잘못된 명령으로 인한 무한 재시도를 방지한다.
- **구현**: 명령 등록 시 서버가 `commandNonce`를 증가시키고, 기기는 실행 전 `lastNonce`를 먼저 기록한 뒤 다음 동기화에 `appliedNonce`를 반환해 서버의 `pendingCommand`를 비운다.

### In-Memory Rate Limiting & Constant-Time Comparison
- **위치**: `admin-web/server.js` (`authFailures`, `createCounts`, `safeEqual`)
- **목적**: 페어링 코드 무차별 대입 공격 및 기기 무제한 발급 남용을 방지한다.
- **구현**: `IP|deviceId` 키 기반 실패 횟수 제한(10분 내 10회), 시간당 기기 발급 10회 제한, SHA-256 + `crypto.timingSafeEqual` 비교.

## 핵심 의존성
- **Android Platform SDK**: API 34 (`android.jar`, minSdk 23) — `app/`, `admin-app/` — 외부 AndroidX/서드파티 라이브러리 없이 순수 프레임워크 API만 사용
- **express**: `^4.21.2` — `admin-web/server.js` — HTTP REST API 및 정적 파일 서빙
- **firebase-admin**: `^13.0.2` — `admin-web/server.js` — Cloud Firestore Admin 접근 및 Firebase ID 토큰 검증
- **Firebase Web SDK**: `11.1.0` (CDN ES Module) — `admin-web/public/index.html` — 브라우저 Google OAuth 로그인 및 Firestore 실시간 구독
