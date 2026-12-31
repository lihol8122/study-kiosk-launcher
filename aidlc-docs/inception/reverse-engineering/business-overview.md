# 비즈니스 개요 (Business Overview)

## 비즈니스 맥락 도식

### Mermaid 도식
```mermaid
flowchart LR
    Student["학생 / 학습자"] --> Launcher["학습 런처 (app/)<br/>Device Owner 키오스크"]
    Parent["관리자 / 보호자"] --> AdminApp["원격 관리자 앱 (admin-app/)<br/>Android APK"]
    Parent --> AdminWeb["원격 관리자 웹 (admin-web/)<br/>Web Dashboard"]
    AdminApp --> Backend["관리자 백엔드 서버<br/>Express + Cloud Run"]
    AdminWeb --> FirebaseAuth["Firebase Authentication<br/>Google 로그인"]
    AdminWeb --> Firestore["Cloud Firestore<br/>study-kiosk-db"]
    AdminWeb --> Backend
    Launcher -->|"20초 주기 동기화 / 위치 보고"| Backend
    Backend --> Firestore
```

### 텍스트 대안
```text
학생 / 학습자 -> 학습 런처 (app/, Device Owner 키오스크)
관리자 / 보호자 -> 원격 관리자 앱 (admin-app/) -> Express 백엔드 (Cloud Run) -> Cloud Firestore (study-kiosk-db)
관리자 / 보호자 -> 원격 관리자 웹 (admin-web/) -> Firebase Auth / Cloud Firestore / Express 백엔드
학습 런처 (app/) -> Express 백엔드 (/api/device/sync, 20초 주기 상태 보고 및 정책/원격 명령 수신)
```

## 비즈니스 설명
- **비즈니스 설명**: 안드로이드 기기(구형 스마트폰·태블릿 등)를 학습 전용 키오스크 기기로 전환하여, 관리자가 허용한 앱만 실행할 수 있게 하고 외부 하이퍼링크(브라우저 이탈)를 차단하며, 앱별 사용 시간 제한·야간 취침 잠금·원격 위치 조회 및 알림 전송을 로컬 및 원격(모바일 앱 / 웹 대시보드)으로 통합 관리하는 시스템이다.
- **비즈니스 트랜잭션**:
  1. **기기 초기 프로비저닝 및 완전 잠금 활성화**: ADB 스크립트(`install.bat`, `install_s8.bat`)로 APK 설치 및 Device Owner 등록 후, LockTask 모드·기본 홈 런처 고정·사용자 제한·브라우저 숨김을 적용한다.
  2. **기기 페어링 및 계정 연동**: 관리자 앱(`/api/admin/create`) 또는 관리자 웹(Firestore 직접 생성 또는 `/api/admin/claim`)에서 기기 ID와 페어링 코드를 발급하고 학습 기기 런처에 등록하여 원격 제어를 연결한다.
  3. **허용 앱 화이트리스트 및 시간 제한 관리**: 관리자 메뉴(로컬 PIN 인증) 또는 원격 관리자(앱/웹)에서 허용 앱 목록, 1회 연속 사용 제한(분), 일일 총 사용 제한(분), 백그라운드 오디오 카운트 여부를 설정한다.
  4. **실시간 타이머 집행 및 강제 복귀**: 허용 앱 실행 시 `AlarmManager` 기반 만료/30초 경고 타이머와 상단 오버레이(`TimerOverlayService`)를 실행하고, 만료 시 오디오 정지·백그라운드 종료·런처 홈 복귀를 수행한다.
  5. **주기적 클라우드 동기화 및 원격 명령 수행**: 학습 기기가 20초 주기 및 `onResume` 시 `/api/device/sync`로 배터리·현재 실행 앱·사용량·위치를 보고하고, 최신 정책 및 일회성 원격 명령(`extend`, `reset`, `toast`, `home`, `locate`, `setpin`)을 수신해 적용한다.
  6. **외부 하이퍼링크 차단**: 허용 앱 내부에서 `http://` 또는 `https://` 링크 호출 시 `LinkBlockerActivity`가 기본 핸들러로 가로채어 즉시 차단한다.
  7. **야간 취침 시간 잠금**: 설정된 취침 시간대(`bedtimeStart` ~ `bedtimeEnd`)에 앱 실행을 차단하되, 관리자 PIN 인증 시 일시적 예외 실행을 허용한다.
  8. **로컬 관리자 인증 및 비상 복구**: 상단 시계 5회 탭 또는 잠금 배지 길게 누르기로 PIN 인증(5회 실패 시 지수 백오프 잠금) 후 설정을 변경하며, PIN 분실 시 ADB `PinResetReceiver`(`reset_pin.bat`)로 초기화한다.
- **비즈니스 용어집**:
  - **Device Owner (기기 소유자)**: 안드로이드 `DevicePolicyManager` 최상위 관리 권한으로, LockTask 화이트리스트, 앱 숨김, 기본 홈 고정, 권한 자동 부여를 수행한다.
  - **LockTask 모드 (완전 잠금)**: 허용된 패키지 외 앱 전환·상태바 풀다운·시스템 이탈을 차단하는 키오스크 잠금 모드.
  - **페어링 코드 (Pairing Code)**: 기기 ID와 함께 학습 기기 및 관리자 APK가 백엔드 API를 인증하는 4~16자리 영숫자 비밀 코드.
  - **일회성 원격 명령 (Pending Command / Command Nonce)**: 단조 증가하는 `commandNonce`로 중복 실행을 방지하는 원격 지시(`extend:pkg:min`, `reset:pkg`, `toast:msg`, `home`, `locate`, `setpin:pin`).
  - **Push Local**: 기기 로컬 관리자 메뉴에서 변경한 정책이 서버 정책에 덮어쓰이지 않도록 시퀀스 번호 비교를 통해 우선 업로드하는 충돌 해결 메커니즘.

## 컴포넌트 수준 비즈니스 설명

### app (학습 런처 APK - `com.study.kiosklauncher`)
- **목적**: 학생이 사용하는 안드로이드 기기를 학습 전용 환경으로 잠그고, 허용 앱 실행·타이머 집행·하이퍼링크 차단·클라우드 동기화를 수행한다.
- **책임**: 화이트리스트 홈 UI 및 드래그 정렬, Device Owner 정책 집행, 앱별 일일/1회 타이머 및 오버레이 표시, 취침 잠금, PIN 보호 로컬 관리자 메뉴, 20초 주기 원격 동기화 및 위치·알림 처리.

### admin-app (원격 관리자 APK - `com.study.kioskadmin`)
- **목적**: 보호자/관리자가 자신의 안드로이드 스마트폰에서 학습 기기의 상태를 조회하고 정책·원격 명령을 제어한다.
- **책임**: 새 기기 발급 및 기존 기기 페어링, 잠금/링크차단 토글, 앱별 허용·시간 제한·연장·초기화, 취침 시간 설정, 원격 알림 전송, 강제 홈 복귀, 원격 PIN 변경, 위치 조회 및 지도 연동.

### admin-web (원격 관리자 웹 및 API 서버 - `study-kiosk-admin`)
- **목적**: 학습 기기·관리자 앱·웹 대시보드 간의 중앙 REST API 서버 역할과 Google 계정 기반 멀티 기기 웹 관리 콘솔을 제공한다.
- **책임**: Express REST API(`/api/device/sync`, `/api/admin/*`, `/api/config`), 브루트포스 스로틀링 및 입력 정제, Cloud Firestore(`study-kiosk-db`) 읽기/쓰기 및 보안 규칙(`firestore.rules`) 적용, Firebase Auth 기반 웹 대시보드(`public/index.html`) 제공.

### deployment-scripts (빌드 및 ADB 설치 스크립트)
- **목적**: Gradle 없이 Android SDK CLI로 두 APK를 빌드·서명하고, Windows PC에서 ADB로 학습 기기 및 관리자 폰에 일괄 설치·권한 부여·PIN 초기화를 수행한다.
- **책임**: `build_apk.sh`, `admin-app/build_apk.sh`, `install.bat`, `install_admin.bat`, `install_s8.bat`, `reset_pin.bat`.
