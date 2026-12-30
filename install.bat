@echo off
chcp 65001 >nul
echo ==================================================
echo   학습 런처 (Study Kiosk) 공용 안드로이드 설치기
echo ==================================================
echo.

echo [1/4] GitHub에서 최신 APK 내려받는 중...
git pull origin main
if errorlevel 1 (
    echo [경고] git pull 실패 - 로컬 APK로 계속 진행합니다.
)
echo.

echo [2/4] 연결된 안드로이드 기기 확인 중...
where adb >nul 2>&1
if errorlevel 1 (
    echo [오류] adb가 설치되어 있지 않습니다.
    echo PowerShell에서 아래 명령어로 설치 후 다시 실행해 주세요:
    echo   winget install Google.PlatformTools
    pause
    exit /b 1
)
adb devices
echo.
echo 위 목록에 기기가 'device' 상태로 표시되어 있어야 합니다.
echo (unauthorized로 뜨면 폰 화면에서 'USB 디버깅 허용'을 눌러주세요)
echo.

echo 설치할 구성을 선택하세요:
echo   1) 학습 기기용 (학습 런처 + 영어/백과사전 + 완전 잠금)
echo   2) 관리자 폰용 (런처 관리자 앱만 설치)
echo   3) 전체 설치 (런처 + 사전 + 관리자)
set /p MODE="번호 입력 (1/2/3, 기본=1): "
if "%MODE%"=="" set MODE=1

echo.
if "%MODE%"=="2" goto INSTALL_ADMIN

echo [3/4] 학습 런처 및 영어사전/백과사전 APK 설치 중...
adb install -r releases\StudyKioskLauncher-v1.0.0.apk
if errorlevel 1 (
    echo [오류] 학습 런처 APK 설치 실패.
    pause
    exit /b 1
)
if exist releases\WordKiosk-v1.0.0.apk (
    adb install -r releases\WordKiosk-v1.0.0.apk
    echo 영어사전/백과사전 APK 설치 완료!
)

if "%MODE%"=="3" (
    if exist releases\StudyKioskAdmin-v1.0.0.apk (
        adb install -r releases\StudyKioskAdmin-v1.0.0.apk
        echo 런처 관리자 APK 설치 완료!
    )
)

echo.
echo [4/4] 상단 타이머 팝업/위치 권한 및 완전 잠금 설정 중...
adb shell appops set com.study.kiosklauncher SYSTEM_ALERT_WINDOW allow
adb shell pm grant com.study.kiosklauncher android.permission.ACCESS_FINE_LOCATION
adb shell pm grant com.study.kiosklauncher android.permission.ACCESS_COARSE_LOCATION
adb shell dpm set-device-owner com.study.kiosklauncher/.KioskDeviceAdminReceiver
goto DONE

:INSTALL_ADMIN
echo [3/4] 런처 관리자 APK 설치 중...
adb install -r releases\StudyKioskAdmin-v1.0.0.apk
if errorlevel 1 (
    echo [안내] 서명이 바뀐 새 버전입니다. 기존 관리자 앱을 삭제하고 다시 설치합니다.
    echo        설치 후 기기 ID와 페어링 코드를 다시 입력해 주세요.
    adb uninstall com.study.kioskadmin
    adb install releases\StudyKioskAdmin-v1.0.0.apk
)
if errorlevel 1 (
    echo [오류] 관리자 APK 설치 실패.
    pause
    exit /b 1
)
echo.
echo [4/4] 관리자 앱 설치 완료!

:DONE
echo.
echo ==================================================
echo 완료!
echo - 학습 기기: '학습 런처' 실행 (상단 시계 5회 탭 / 초기 PIN: 1234)
echo - 관리자 폰: '런처 관리자' 실행 후 기기 ID와 페어링 코드 입력
echo ==================================================
pause
