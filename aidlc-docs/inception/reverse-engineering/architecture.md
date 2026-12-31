# 시스템 아키텍처 (System Architecture)

## 시스템 개요
`study-kiosk-launcher`는 3개의 주요 실행 컴포넌트(`app/`, `admin-app/`, `admin-web/`)와 빌드·설치 스크립트(`deployment-scripts`)로 구성된 멀티 컴포넌트 모바일/클라우드 키오스크 관리 시스템이다.
학습 기기(`app/`)는 Android Device Owner 권한을 사용해 시스템 수준 제어를 수행하며, 중앙 Node.js/Express 서버(`admin-web/server.js`, Google Cloud Run 배포 대상) 및 Cloud Firestore(`study-kiosk-db`)를 통해 관리자 APK(`admin-app/`) 및 관리자 웹 대시보드(`admin-web/public/index.html`)와 비동기 폴링 및 실시간 스냅샷 방식으로 연동한다.

## 아키텍처 도식

### Mermaid 도식
```mermaid
flowchart TB
    subgraph Device["학습 기기 (Android Device Owner)"]
        AppMain["MainActivity<br/>홈 그리드 / 관리자 메뉴"]
        KioskMgr["KioskManager<br/>DPM / 타이머 / PIN / Prefs"]
        CloudSync["CloudSyncManager<br/>HTTP 동기화 / 위치 수집"]
        TimerRcv["TimerReceiver &amp; TimerOverlayService<br/>알람 만료 / 상단 타이머"]
        Receivers["BootReceiver / PinResetReceiver<br/>LinkBlockerActivity / KioskDeviceAdminReceiver"]
        AppMain --> KioskMgr
        AppMain --> CloudSync
        AppMain --> TimerRcv
        TimerRcv --> KioskMgr
        Receivers --> KioskMgr
    end

    subgraph AdminPhone["관리자 폰 (Android)"]
        AdminApp["admin-app MainActivity<br/>원격 제어 UI / HTTP 클라이언트"]
    end

    subgraph Browser["관리자 웹 브라우저"]
        AdminWebUI["admin-web/public/index.html<br/>SPA 대시보드 (Firebase Web SDK)"]
    end

    subgraph Cloud["Google Cloud / Firebase"]
        Express["admin-web/server.js<br/>Express REST API (Cloud Run)"]
        Firestore[("Cloud Firestore<br/>database: study-kiosk-db")]
        FirebaseAuth["Firebase Auth<br/>Google OAuth"]
    end

    subgraph Ops["로컬 PC (빌드 / 설치)"]
        Scripts["deployment-scripts<br/>build_apk.sh / install*.bat / reset_pin.bat"]
    end

    CloudSync -->|"POST /api/device/sync"| Express
    AdminApp -->|"POST /api/admin/device, update, create"| Express
    AdminWebUI -->|"GET /api/config, POST /api/admin/claim"| Express
    AdminWebUI -->|"Google 로그인"| FirebaseAuth
    AdminWebUI -->|"실시간 onSnapshot / CRUD"| Firestore
    Express -->|"firebase-admin SDK"| Firestore
    Express -->|"ID 토큰 검증"| FirebaseAuth
    Scripts -.->|"ADB 설치 / DPM 등록 / PIN 리셋"| Device
    Scripts -.->|"ADB 설치"| AdminPhone
```

### 텍스트 대안
```text
[학습 기기 (app/)]
  MainActivity -> KioskManager (DPM, SharedPreferences, 타이머, PIN)
  MainActivity -> CloudSyncManager -> POST /api/device/sync -> [admin-web/server.js]
  MainActivity -> TimerReceiver & TimerOverlayService
  BootReceiver / PinResetReceiver / LinkBlockerActivity / KioskDeviceAdminReceiver -> KioskManager

[관리자 폰 (admin-app/)]
  MainActivity -> POST /api/admin/device, /api/admin/update, /api/admin/create -> [admin-web/server.js]

[관리자 웹 (admin-web/public/index.html)]
  Firebase Auth (Google OAuth)
  Cloud Firestore (study-kiosk-db) 직접 실시간 구독/수정
  GET /api/config, POST /api/admin/claim -> [admin-web/server.js]

[로컬 PC (deployment-scripts)]
  build_apk.sh, admin-app/build_apk.sh -> APK 빌드/서명
  install.bat, install_admin.bat, install_s8.bat, reset_pin.bat -> ADB 배포 및 기기 설정
```

## 컴포넌트 설명

### app (학습 런처 APK)
- **목적**: 안드로이드 학습 기기의 홈 런처이자 Device Owner 정책 집행 엔진.
- **책임**: 허용 앱 그리드 표시·드래그 정렬, LockTask 및 하이퍼링크 차단 적용, 앱별 1회/일일 사용 시간 제한 및 오버레이 타이머, 취침 잠금, PIN 보호 로컬 관리자 메뉴, 20초 주기 클라우드 동기화 및 원격 명령 실행.
- **의존성**: Android SDK (API 23~34), `admin-web` REST API (`/api/device/sync`).
- **유형**: Application

### admin-app (원격 관리자 APK)
- **목적**: 관리자 스마트폰에서 학습 기기를 원격 조회·제어하는 경량 안드로이드 앱.
- **책임**: 기기 발급·연결, 잠금/링크차단/취침 설정, 앱 허용 및 시간 제한/연장/초기화, 원격 알림·강제 홈 복귀·원격 PIN 변경, 위치 조회 및 지도 앱 실행.
- **의존성**: Android SDK (API 23~34), `admin-web` REST API (`/api/admin/create`, `/api/admin/device`, `/api/admin/update`).
- **유형**: Application

### admin-web (원격 관리자 웹 및 API 서버)
- **목적**: 학습 기기와 관리자 앱을 위한 인증된 HTTP API 서버 및 Google 계정 연동 웹 대시보드 제공.
- **책임**: Express 기반 REST API 제공, 페어링 코드 기반 인증 및 메모리 내 스로틀링, 입력 정제(`sanitizeApp`), Firestore 문서 동기화 및 `firestore.rules` 기반 웹 접근 제어, SPA 정적 호스팅.
- **의존성**: Node.js, Express 4.x, `firebase-admin` 13.x, Firebase Web SDK 11.1.0 (CDN), Cloud Firestore (`study-kiosk-db`), Firebase Auth.
- **유형**: Application

### deployment-scripts (빌드 및 설치 스크립트)
- **목적**: 안드로이드 APK 직접 빌드(aapt2/javac/d8/zipalign/apksigner) 및 Windows ADB 기기 프로비저닝 자동화.
- **책임**: 서명된 APK 생성, GitHub 최신 릴리즈 pull, ADB 설치, 오버레이/위치 권한 부여, Device Owner 등록, PIN 초기화 브로드캐스트 전송.
- **의존성**: Android Build Tools 35.0.0, Android Platform 34, JDK (`javac`, `keytool`), `zip`, ADB (`Google.PlatformTools`), Git.
- **유형**: Infrastructure (배포/빌드 스크립트)

## 데이터 흐름

### 주요 워크플로우: 정책 변경 및 원격 명령 동기화 (Mermaid Sequence)
```mermaid
sequenceDiagram
    participant Admin as 관리자 (admin-app / admin-web)
    participant Server as Express API (admin-web/server.js)
    participant DB as Cloud Firestore (study-kiosk-db)
    participant Phone as 학습 기기 (app/CloudSyncManager)

    Admin->>Server: POST /api/admin/update (정책 또는 command)
    Server->>DB: devices/{deviceId} 업데이트 (commandNonce + 1)
    Server-->>Admin: 200 OK

    Note over Phone: 20초 주기 또는 onResume
    Phone->>Server: POST /api/device/sync (installedApps, batteryPct, usedSec, appliedNonce, pushLocal)
    Server->>DB: 상태/사용량 병합 및 업데이트 (appliedNonce 일치 시 pendingCommand 비움)
    Server-->>Phone: 200 OK (최신 정책, commandNonce, pendingCommand)
    Phone->>Phone: 허용 앱/시간제한/취침시간 반영 및 일회성 명령 실행
```

### 텍스트 대안
```text
1. 관리자(admin-app 또는 admin-web)가 정책 변경 또는 원격 명령을 전송한다.
2. Express API(또는 웹에서 직접 Firestore)가 devices/{deviceId} 문서를 갱신하고 원격 명령 시 commandNonce를 1 증가시킨다.
3. 학습 기기(app/CloudSyncManager)가 20초 주기 또는 onResume 시 POST /api/device/sync로 설치 앱 목록, 사용량, 배터리, 위치, appliedNonce를 전송한다.
4. 서버가 정책과 사용량을 병합하여 Firestore에 저장하고, 최신 정책 및 미실행 pendingCommand를 응답한다.
5. 학습 기기가 응답을 로컬 SharedPreferences 및 DevicePolicyManager에 반영하고, 신규 nonce 명령을 1회 실행한다.
```

## 연동 지점
- **외부 API**:
  - `https://study-kiosk-admin-15362103157.asia-southeast1.run.app` (기본 Cloud Run 백엔드 서버 URL, `app/` 및 `admin-app/`에서 호출)
  - Firebase Web SDK CDN (`https://www.gstatic.com/firebasejs/11.1.0/...`, `admin-web/public/index.html`에서 로드)
  - Google Maps URI (`geo:` 및 `https://www.google.com/maps?q=...`, `admin-app` 위치 보기)
- **데이터베이스**:
  - Cloud Firestore (프로젝트: `dulcet-booth-s5p7n`, 데이터베이스 ID: `study-kiosk-db`, 컬렉션: `devices/{deviceId}`)
  - Android `SharedPreferences` (`study_launcher_prefs`, `study_cloud_sync_prefs`, `study_admin_app_prefs` — 로컬 상태 및 정책 캐시)
- **서드파티 서비스**:
  - Firebase Authentication (Google OAuth 로그인 — `admin-web` 대시보드)
  - Google Cloud Run (`K_SERVICE` 환경변수 기반 호스트 바인딩 감지)

## 인프라 컴포넌트
- **인프라 정의 (IaC)**: 없음 (Terraform, CDK, CloudFormation 등 IaC 파일 없음)
- **배포 모델**:
  - `admin-web`: Google Cloud Run (`K_SERVICE` 감지 시 `0.0.0.0:$PORT`, 로컬 시 `127.0.0.1:8080`) + Firebase 프로젝트(`dulcet-booth-s5p7n`, `.firebaserc`, `firestore.rules`, `.gcloudignore`)
  - `app` & `admin-app`: `build_apk.sh` / `admin-app/build_apk.sh`로 APK 빌드 후 `releases/` 커밋 및 Windows `install*.bat`으로 USB ADB 설치
- **네트워킹**:
  - HTTPS 기반 클라이언트-서버 통신 (`HttpURLConnection` / `fetch`)
  - Express `trust proxy = 1` 설정 (Google Cloud Run 단일 프론트엔드 프록시 뒤 실제 클라이언트 IP 추출용)
  - Firestore 보안 규칙(`firestore.rules`): 인증된 `ownerId` 본인 문서만 읽기/쓰기 허용, `ownerId`·`pairingCode` 불변 강제, 스키마 검증 적용
