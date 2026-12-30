@echo off
chcp 65001 >nul
echo ==================================================
echo   런처 원격 관리자 (StudyKioskAdmin) 설치기
echo ==================================================
echo.

echo [1/3] GitHub에서 최신 관리자 APK 내려받는 중...
git pull origin main
if errorlevel 1 (
    echo [경고] git pull 실패 - 로컬 APK로 계속 진행합니다.
)
echo.

echo [2/3] 연결된 관리자 폰 확인 중...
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
echo 위 목록에 관리자 폰이 'device' 상태로 표시되어 있어야 합니다.
echo (unauthorized로 뜨면 폰 화면에서 'USB 디버깅 허용'을 눌러주세요)
pause

echo.
echo [3/3] 런처 관리자 APK 설치 중...
adb install -r releases\StudyKioskAdmin-v1.0.0.apk
if errorlevel 1 (
    echo [안내] 서명이 바뀐 새 버전입니다. 기존 관리자 앱을 삭제하고 다시 설치합니다.
    echo        설치 후 기기 ID와 페어링 코드를 다시 입력해 주세요.
    adb uninstall com.study.kioskadmin
    adb install releases\StudyKioskAdmin-v1.0.0.apk
)
if errorlevel 1 (
    echo [오류] 관리자 APK 설치에 실패했습니다.
    pause
    exit /b 1
)

echo.
echo ==================================================
echo 완료! 관리자 폰에서 '런처 관리자' 앱을 실행하세요.
echo 우측 상단 [연결] 버튼에서 기기 ID와 페어링 코드를 입력하면
echo 바로 원격 관리를 시작할 수 있습니다.
echo ==================================================
pause
