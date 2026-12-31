# 기술 스택 (Technology Stack)

## 프로그래밍 언어
- **Java** - `--release 8` (JDK 8 바이트코드 타겟) - 학습 런처(`app/`) 및 관리자 앱(`admin-app/`) 개발
- **JavaScript (CommonJS / ES Module)** - Node.js 런타임 및 브라우저 - `admin-web/server.js` 백엔드 및 `admin-web/public/index.html` 프론트엔드
- **HTML5 / CSS3** - 표준 웹 - `admin-web/public/index.html` 단일 파일 SPA UI
- **XML** - Android Manifest, 레이아웃, 드로어블, 리소스, Device Admin 정책 정의
- **Bash / Windows Batch** - `build_apk.sh`, `admin-app/build_apk.sh`, `install*.bat`, `reset_pin.bat` 빌드·설치 자동화

## 프레임워크
- **Android Platform SDK (순수 Framework API)** - minSdk 23 / targetSdk 34 - 외부 AndroidX·Jetpack 없이 경량 APK 구현 (`DevicePolicyManager`, `AlarmManager`, `WindowManager`, `LocationManager`, `HttpURLConnection`)
- **Express.js** - `^4.21.2` - `admin-web/server.js` REST API 서버 및 정적 파일 호스팅
- **Firebase Admin SDK (`firebase-admin`)** - `^13.0.2` - 서버 측 Cloud Firestore 접근 및 Firebase Auth ID 토큰 검증
- **Firebase Web SDK** - `11.1.0` (gstatic CDN) - 브라우저 Google OAuth 로그인 및 Firestore 실시간 구독(`onSnapshot`)

## 인프라
- **Google Cloud Run** - `admin-web` 백엔드/웹 서버 호스팅 (`https://study-kiosk-admin-15362103157.asia-southeast1.run.app`, `K_SERVICE` 환경변수 기반 바인딩)
- **Cloud Firestore** - Firebase 프로젝트 `dulcet-booth-s5p7n`, 데이터베이스 `study-kiosk-db`, 보안 규칙 `admin-web/firestore.rules`
- **Firebase Authentication** - 관리자 웹 대시보드용 Google OAuth 인증
- **Android ADB (Google.PlatformTools)** - Windows PC에서 USB 연결을 통한 APK 설치, 권한 부여, Device Owner 등록, PIN 초기화

## 빌드 도구
- **Android SDK Build Tools** - `35.0.0` (`aapt2`, `d8`, `zipalign`, `apksigner`) - Gradle 없는 직접 APK 컴파일·패키징·서명
- **JDK (`javac`, `keytool`)** - Java 8 타겟 컴파일 및 RSA 2048비트 키스토어 생성
- **Node.js / Bun** - `admin-web` 런타임 및 패키지 관리(`package.json`, `bun.lock`)

## 테스트 도구
- **없음** - 현재 프로젝트에 구성된 단위/통합/E2E 테스트 프레임워크 없음
