@echo off
chcp 65001 >nul
echo ==================================================
echo   학습 런처 관리자 PIN 초기화 (1234로 리셋)
echo ==================================================
echo.
adb devices
echo.
adb shell am broadcast -n com.study.kiosklauncher/.PinResetReceiver -a com.study.kiosklauncher.ACTION_RESET_PIN
echo.
echo 완료! 관리자 PIN이 초기값(1234)으로 리셋되었습니다.
pause
