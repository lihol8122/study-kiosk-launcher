# 학습 런처 (Study Kiosk Launcher)

안드로이드 기기를 **지정한 앱만 실행 가능하고 외부 하이퍼링크는 차단되는** 학습 전용 기기로 만들어주는 Device Owner 키오스크 런처입니다.

## 주요 기능
- **📱 화이트리스트 전용 홈 화면**: 관리자가 체크한 앱 아이콘만 깔끔한 그리드로 표시됩니다.
- **🔒 시스템 레벨 앱 차단**: 허용되지 않은 앱(Play 스토어, 유튜브, 브라우저, 설정 등)은 실행할 수 없으며, 재부팅 시에도 바로 이 런처로 부팅됩니다.
- **🚫 전역 하이퍼링크 차단**: 허용된 앱 내부에서 웹 링크(`http://`, `https://`)를 눌러도 외부 브라우저로 열리지 않고 차단됩니다. (크롬·삼성 인터넷 자동 숨김 포함)
- **⚡ 전원·키보드 편의 기능**: 잠금 상태에서도 전원 버튼 길게 누르기(전원 끄기/재부팅)와 삼성 키보드 설정(쿼티/천지인)이 정상 작동합니다.

## 관리자 메뉴 (초기 PIN: `1234`)
- 상단 시계 영역을 **빠르게 5회 탭** (또는 우측 상단 잠금 배지 길게 누르기)
- `📱 허용할 앱 선택`: 설치된 앱 중 실행을 허용할 앱 체크/해제
- `🚫 외부 하이퍼링크 차단`: 켜기/끄기 전환
- `🔓 잠금 일시 해제` / `🔒 완전 잠금 다시 켜기`
- `⌨️ 키보드 설정 (쿼티 / 천지인)` / `📶 Wi-Fi 설정 열기` / `🔑 PIN 변경` / `⚠️ Device Owner 해제`

## 설치 방법 (Windows PC)
> 기존에 `word-kiosk-dict` 등 다른 앱이 Device Owner로 등록되어 있다면, 먼저 기존 앱 관리자 메뉴에서 **Device Owner 해제**를 실행한 뒤 진행하세요.

```powershell
cd E:\workspace
git clone https://github.com/lihol8122/study-kiosk-launcher.git
cd study-kiosk-launcher
# 학습 기기용 (학습 런처 + 영어/백과사전 + 완전 잠금)
.\install.bat

# 관리자 폰용 (런처 관리자 앱만 설치)
.\install_admin.bat
```

## 비밀번호(PIN) 분실 시 ADB로 리셋
```powershell
# 초기값(1234)으로 리셋 (또는 reset_pin.bat 더블클릭)
adb shell am broadcast -n com.study.kiosklauncher/.PinResetReceiver -a com.study.kiosklauncher.ACTION_RESET_PIN

# 원하는 번호(예: 5678)로 바로 변경
adb shell am broadcast -n com.study.kiosklauncher/.PinResetReceiver -a com.study.kiosklauncher.ACTION_RESET_PIN --es pin 5678
```
