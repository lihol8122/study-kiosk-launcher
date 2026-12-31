# 빌드 및 테스트 지침 (Build and Test Instructions)

본 문서는 `study-kiosk-launcher`의 4개 Unit(`unit-1-admin-web`, `unit-2-app`, `unit-3-admin-app`, `unit-4-deployment-scripts`) 전체에 대한 빌드, 단위 테스트, 통합 테스트, 속성 기반 테스트(PBT) 및 정적 보안 점검 실행 절차를 정리한다.

## 1. Unit 1: `admin-web` (Node.js 단위 · HTTP API 통합 · Firestore 규칙 · PBT)
```bash
cd admin-web
npm install
# 결정적 seed 재현 실행 (PBT-08)
FC_SEED=20261231 npm test
```
- 개별 실행:
  - 단위 + Firestore 규칙/CSP 정적 점검: `npm run test:unit`
  - HTTP API 통합 테스트 (`/healthz`, `/readyz`, 6개 API, 429, 413, 500 fail-closed, 로그 마스킹): `npm run test:integration`
  - `fast-check` 속성 기반 테스트 (`PBT-03`, `PBT-04`, `PBT-06`): `npm run test:pbt`
  - 공급망 취약점 점검 (`SECURITY-10`): `npm audit --audit-level=high`
- **최종 실행 결과**: **25 / 25 통과 (0 실패)** (`FC_SEED=20261231`)

## 2. Unit 2: `app` (순수 Java 8 도메인 단위 · PBT 테스트)
```bash
mkdir -p app/build-test
javac --release 8 -encoding UTF-8 -d app/build-test \
  app/src/main/java/com/study/kiosklauncher/PinHasher.java \
  app/src/main/java/com/study/kiosklauncher/TimePolicyCalculator.java \
  app/src/main/java/com/study/kiosklauncher/RemoteCommandParser.java \
  app/test/com/study/kiosklauncher/SimplePbt.java \
  app/test/com/study/kiosklauncher/AppDomainUnitTest.java \
  app/test/com/study/kiosklauncher/AppDomainPbtTest.java
PBT_SEED=20261231 java -cp app/build-test com.study.kiosklauncher.AppDomainUnitTest
PBT_SEED=20261231 java -cp app/build-test com.study.kiosklauncher.AppDomainPbtTest
```
- **최종 실행 결과**: `AppDomainUnitTest` **17 / 17 통과**, `AppDomainPbtTest` **5 / 5 속성 (420회 무작위 실행) 통과**

## 3. Unit 3: `admin-app` (순수 Java 8 입력 검증 단위 · PBT 테스트)
```bash
mkdir -p admin-app/build-test
javac --release 8 -encoding UTF-8 -d admin-app/build-test \
  admin-app/app/src/main/java/com/study/kioskadmin/AdminInputValidator.java \
  admin-app/test/com/study/kioskadmin/AdminInputValidatorTest.java
PBT_SEED=20261231 java -cp admin-app/build-test com.study.kioskadmin.AdminInputValidatorTest
```
- **최종 실행 결과**: **11 / 11 예시 단언 + 100회 PBT 통과**

## 4. Unit 4: `deployment-scripts` (APK CLI 빌드 및 정적 보안 점검)
- **로컬 디버그 APK 빌드** (`ANDROID_HOME`에 Build Tools `35.0.0` 및 Platform `android-34` 설치 환경):
  ```bash
  ./build_apk.sh --dev-debug
  ./admin-app/build_apk.sh --dev-debug
  ```
- **릴리즈 APK 빌드** (`signing/signing.env` 또는 환경변수 필수, 미설정 시 fail-closed):
  ```bash
  cp signing/signing.env.example signing/signing.env
  # signing/signing.env 에 실제 SIGNING_STORE_PASS / SIGNING_KEY_PASS 기입 후
  ./build_apk.sh
  ./admin-app/build_apk.sh
  ```
- **정적 보안 검증 결과**:
  - `app/src`, `admin-app/app/src` 내 무음 예외 삼킴(`catch (Exception ignored)`): **0건**
  - `build_apk.sh`, `admin-app/build_apk.sh` 내 하드코딩 비밀번호(`pass:android`): **0건**
  - `admin-web/public/index.html` 내 인라인 `<style>`/`<script>`/`style=`: **0건**
  - **참고**: 현재 Windows 워크스페이스에는 `ANDROID_HOME`(Android SDK `aapt2`/`d8`/`android.jar`)이 미설치되어 있어 전체 APK 패키징은 미실행 상태이며, 위 명령 또는 GitHub Actions CI에서 Android SDK 환경 구성 후 즉시 실행 가능하다.
