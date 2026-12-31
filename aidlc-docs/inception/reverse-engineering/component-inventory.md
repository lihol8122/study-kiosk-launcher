# 컴포넌트 목록 (Component Inventory)

## 애플리케이션 패키지
- `app` (`com.study.kiosklauncher`) - 학습 기기용 Android Device Owner 키오스크 런처 APK
- `admin-app` (`com.study.kioskadmin`) - 보호자/관리자 스마트폰용 원격 제어 Android APK
- `admin-web` (`study-kiosk-admin`) - Express REST API 백엔드 서버 및 Firebase 기반 원격 관리자 웹 대시보드

## 인프라 패키지
- `deployment-scripts` (루트 `build_apk.sh`, `admin-app/build_apk.sh`, `install.bat`, `install_admin.bat`, `install_s8.bat`, `reset_pin.bat`) - 커스텀 CLI 스크립트 - APK 빌드·서명 및 Windows ADB 기기 프로비저닝 (IaC 도구는 없음)

## 공용 패키지
- 없음 (각 컴포넌트가 독립적으로 데이터 스키마 및 API 계약을 구현함)

## 테스트 패키지
- 없음 (단위 테스트, 통합 테스트, E2E 테스트 패키지 미구현)

## 전체 개수
- **전체 패키지**: 4
- **Application**: 3 (`app`, `admin-app`, `admin-web`)
- **Infrastructure**: 1 (`deployment-scripts`)
- **Shared**: 0
- **Test**: 0
