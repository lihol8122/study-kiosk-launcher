# 의존성 (Dependencies)

## 내부 의존성

### Mermaid 도식
```mermaid
flowchart LR
    App["app (com.study.kiosklauncher)"] -->|"HTTPS JSON (/api/device/sync)"| AdminWeb["admin-web (study-kiosk-admin)"]
    AdminApp["admin-app (com.study.kioskadmin)"] -->|"HTTPS JSON (/api/admin/*)"| AdminWeb
    Scripts["deployment-scripts"] -->|"빌드 / 서명 / ADB 설치"| App
    Scripts -->|"빌드 / 서명 / ADB 설치"| AdminApp
```

### 텍스트 대안
```text
app -> admin-web (Runtime: HTTPS JSON /api/device/sync)
admin-app -> admin-web (Runtime: HTTPS JSON /api/admin/device, /api/admin/update, /api/admin/create)
deployment-scripts -> app, admin-app (Build/Deploy: APK 빌드·서명 및 ADB 설치)
```

### `app` 이 `admin-web` 에 의존
- **유형**: Runtime (네트워크 API 계약)
- **이유**: 원격 관리 활성화 시 20초 주기 및 `onResume`마다 `/api/device/sync`를 호출해 정책을 수신하고 상태/사용량/위치를 보고한다.

### `admin-app` 이 `admin-web` 에 의존
- **유형**: Runtime (네트워크 API 계약)
- **이유**: 새 기기 발급(`/api/admin/create`), 상태 조회(`/api/admin/device`), 정책 수정 및 원격 명령 전송(`/api/admin/update`)을 위해 백엔드 API를 호출한다.

### `deployment-scripts` 가 `app` 과 `admin-app` 에 의존
- **유형**: Build / Deploy
- **이유**: `build_apk.sh`, `admin-app/build_apk.sh`가 각 앱의 소스·리소스와 `signing/*.keystore`를 참조해 APK를 생성하고, `install*.bat`이 `releases/*.apk`를 ADB로 설치한다.

## 외부 의존성

### Android Platform SDK (`android-34`)
- **버전**: API 34 (minSdk 23, build-tools 35.0.0)
- **목적**: `app` 및 `admin-app` 컴파일 및 Android 프레임워크 API 제공 (서드파티 JAR/AAR 없음)
- **라이선스**: Apache-2.0 / Android SDK License

### `express` (`admin-web/package.json`)
- **버전**: `^4.21.2`
- **목적**: `admin-web/server.js`의 HTTP 라우팅, JSON 본문 파싱, 정적 파일 서빙, 오류 처리 미들웨어
- **라이선스**: MIT

### `firebase-admin` (`admin-web/package.json`)
- **버전**: `^13.0.2`
- **목적**: Cloud Firestore(`study-kiosk-db`) 서버 측 읽기/쓰기 및 Firebase Auth ID 토큰 검증(`/api/admin/claim`)
- **라이선스**: Apache-2.0

### Firebase Web SDK (`admin-web/public/index.html`)
- **버전**: `11.1.0` (gstatic CDN)
- **목적**: 브라우저에서 Google OAuth 로그인(`firebase-auth.js`) 및 Firestore 실시간 스냅샷(`firebase-firestore.js`) 처리
- **라이선스**: Apache-2.0
