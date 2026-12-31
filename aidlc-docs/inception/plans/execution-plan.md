# 실행 계획 (Execution Plan)

## 상세 분석 요약

### 변환 범위 (Brownfield)
- **변환 유형**: Multi-component Security & Resiliency Hardening + Structural Refactoring + Automated Test Suite
- **주요 변경**:
  1. `admin-web/`: DI 모듈 분리(`src/validators.js`, `src/rate-limiter.js`, `src/security-middleware.js`, `src/app.js`), Firestore 분산 스로틀링(`rate_limits/{key}`), 보안 헤더/구조화 로깅/헬스체크(`/healthz`, `/readyz`), `public/index.html` → HTML/CSS/JS 분리, `firestore.rules` 보강, 단위·통합·Firestore 규칙·PBT(`fast-check`) 테스트 구축
  2. `app/`: `PinHasher`(PBKDF2-HMAC-SHA256 100,000회 + 레거시 자동 마이그레이션), `TimePolicyCalculator`, `RemoteCommandParser`, `KioskLogger`, `AdminMenuController`, `RemoteCommandExecutor` 분리, 무음 예외 제거, HTTP 타임아웃·지수 백오프, HTTPS 강제, JVM 단위·PBT 테스트 구축
  3. `admin-app/`: `AdminApiClient`, `AdminPrefsStore`, `AdminDialogs`, `AdminInputValidator`, `KioskLogger` 분리, HTTPS 강제, 타임아웃·예외 로깅, JVM 단위·PBT 테스트 구축
  4. `deployment-scripts`: `build_apk.sh` / `admin-app/build_apk.sh` 서명 비밀번호·SDK 경로·버전·URL 외부화(fail-closed), `.gitignore` 보강, GitHub Actions CI 워크플로우 및 경량 변경 관리/COE 운영 문서 정의
- **관련 컴포넌트**: `admin-web`, `app`, `admin-app`, `deployment-scripts`

### 변경 영향 평가
- **사용자에게 보이는 변경**: Yes — 웹 대시보드 엄격 CSP 적용 및 정적 리소스 분리, Android 오프라인 복원력·HTTPS 검증·PIN 자동 마이그레이션 (기존 UI/기능 100% 보존)
- **구조 변경**: Yes — 3개 거대 파일 분리 및 `admin-web` DI 구조 도입
- **데이터 모델 변경**: Partial (하위 호환) — `devices/{deviceId}` 스키마 불변, 서버 전용 `rate_limits/{key}` 컬렉션 추가
- **API 변경**: Additive — 기존 6개 엔드포인트 100% 호환 유지, `GET /healthz` 및 `GET /readyz` 추가
- **NFR 영향**: High — `security-baseline`(15), `resiliency-baseline`(15), `property-based-testing`(10) 전면 적용

### 위험 평가
- **위험 수준**: High (시스템 4개 컴포넌트 전체 변경 및 Android Device Owner 보안 경계 포함)
- **롤백 복잡도**: Easy (Cloud Run 이전 리비전 전환, 이전 서명 APK 재설치, Git 커밋 단위 롤백)
- **테스트 복잡도**: Complex (Node.js 단위/HTTP 통합/Firestore 규칙/PBT + Java 8 순수 로직 단위/PBT + CLI 빌드 검증)

## 워크플로우 시각화

### Mermaid 도식
```mermaid
flowchart TD
    Start(["사용자 요청"])

    subgraph INCEPTION["🔵 INCEPTION PHASE"]
        WD["Workspace Detection<br/><b>COMPLETED</b>"]
        RE["Reverse Engineering<br/><b>COMPLETED</b>"]
        RA["Requirements Analysis<br/><b>COMPLETED</b>"]
        US["User Stories<br/><b>COMPLETED</b>"]
        WP["Workflow Planning<br/><b>COMPLETED</b>"]
        AD["Application Design<br/><b>EXECUTE</b>"]
        UG["Units Generation<br/><b>EXECUTE</b>"]
    end

    subgraph CONSTRUCTION["🟢 CONSTRUCTION PHASE"]
        FD["Functional Design<br/><b>EXECUTE</b>"]
        NFRA["NFR Requirements<br/><b>EXECUTE</b>"]
        NFRD["NFR Design<br/><b>EXECUTE</b>"]
        ID["Infrastructure Design<br/><b>EXECUTE</b>"]
        CG["Code Generation<br/><b>EXECUTE</b>"]
        BT["Build and Test<br/><b>EXECUTE</b>"]
    end

    subgraph OPERATIONS["🟡 OPERATIONS PHASE"]
        DPL["Deployment Pipeline<br/><b>SKIP</b>"]
        ENV["Environment Provisioning<br/><b>SKIP</b>"]
        DEX["Deployment Execution<br/><b>SKIP</b>"]
        OBS["Observability Setup<br/><b>SKIP</b>"]
        INC["Incident Response<br/><b>SKIP</b>"]
        PERF["Performance Validation<br/><b>SKIP</b>"]
        FBO["Feedback & Optimization<br/><b>SKIP</b>"]
    end

    Start --> WD --> RE --> RA --> US --> WP --> AD --> UG
    UG --> FD --> NFRA --> NFRD --> ID --> CG --> BT --> End(["완료"])

    style WD fill:#4CAF50,stroke:#1B5E20,stroke-width:3px,color:#fff
    style RE fill:#4CAF50,stroke:#1B5E20,stroke-width:3px,color:#fff
    style RA fill:#4CAF50,stroke:#1B5E20,stroke-width:3px,color:#fff
    style US fill:#4CAF50,stroke:#1B5E20,stroke-width:3px,color:#fff
    style WP fill:#4CAF50,stroke:#1B5E20,stroke-width:3px,color:#fff
    style AD fill:#FFA726,stroke:#E65100,stroke-width:3px,stroke-dasharray: 5 5,color:#000
    style UG fill:#FFA726,stroke:#E65100,stroke-width:3px,stroke-dasharray: 5 5,color:#000
    style FD fill:#FFA726,stroke:#E65100,stroke-width:3px,stroke-dasharray: 5 5,color:#000
    style NFRA fill:#FFA726,stroke:#E65100,stroke-width:3px,stroke-dasharray: 5 5,color:#000
    style NFRD fill:#FFA726,stroke:#E65100,stroke-width:3px,stroke-dasharray: 5 5,color:#000
    style ID fill:#FFA726,stroke:#E65100,stroke-width:3px,stroke-dasharray: 5 5,color:#000
    style CG fill:#4CAF50,stroke:#1B5E20,stroke-width:3px,color:#fff
    style BT fill:#4CAF50,stroke:#1B5E20,stroke-width:3px,color:#fff
    style DPL fill:#BDBDBD,stroke:#424242,stroke-width:2px,stroke-dasharray: 5 5,color:#000
    style ENV fill:#BDBDBD,stroke:#424242,stroke-width:2px,stroke-dasharray: 5 5,color:#000
    style DEX fill:#BDBDBD,stroke:#424242,stroke-width:2px,stroke-dasharray: 5 5,color:#000
    style OBS fill:#BDBDBD,stroke:#424242,stroke-width:2px,stroke-dasharray: 5 5,color:#000
    style INC fill:#BDBDBD,stroke:#424242,stroke-width:2px,stroke-dasharray: 5 5,color:#000
    style PERF fill:#BDBDBD,stroke:#424242,stroke-width:2px,stroke-dasharray: 5 5,color:#000
    style FBO fill:#BDBDBD,stroke:#424242,stroke-width:2px,stroke-dasharray: 5 5,color:#000
    style Start fill:#CE93D8,stroke:#6A1B9A,stroke-width:3px,color:#000
    style End fill:#CE93D8,stroke:#6A1B9A,stroke-width:3px,color:#000
```

### 텍스트 대안
```text
INCEPTION: Workspace Detection (COMPLETED) -> Reverse Engineering (COMPLETED) -> Requirements Analysis (COMPLETED) -> User Stories (COMPLETED) -> Workflow Planning (COMPLETED) -> Application Design (EXECUTE) -> Units Generation (EXECUTE)
CONSTRUCTION: Functional Design (EXECUTE) -> NFR Requirements (EXECUTE) -> NFR Design (EXECUTE) -> Infrastructure Design (EXECUTE) -> Code Generation (EXECUTE) -> Build and Test (EXECUTE)
OPERATIONS: All 7 stages SKIP (사용자 요청 범위가 Build and Test 완료까지이며, 실제 클라우드 운영 배포 실행은 별도 승인 필요)
```

## 실행할 Phase

### 🔵 INCEPTION PHASE
- [x] Workspace Detection (COMPLETED)
- [x] Reverse Engineering (COMPLETED)
- [x] Requirements Analysis (COMPLETED)
- [x] User Stories (COMPLETED)
- [x] Workflow Planning (COMPLETED)
- [ ] Application Design - EXECUTE
  - **근거 (Rationale)**: 3개 거대 파일의 모듈 분리, DI 경계, 순수 Java 도메인 모듈 및 인터페이스 계약 정의가 필요함.
- [ ] Units Generation - EXECUTE
  - **근거 (Rationale)**: 4개 독립 컴포넌트(`admin-web`, `app`, `admin-app`, `deployment-scripts`)를 의존 순서에 따라 단위별 설계·구현·테스트해야 함.

### 🟢 CONSTRUCTION PHASE
- [ ] Functional Design - EXECUTE
  - **근거 (Rationale)**: PIN 마이그레이션, 분산 스로틀링, 입력 정제·병합, 시간 계산, 원격 명령 파싱 등 비즈니스 규칙 및 `PBT-01` 테스트 가능 속성 식별 필요.
- [ ] NFR Requirements - EXECUTE
  - **근거 (Rationale)**: `security-baseline`, `resiliency-baseline`, `property-based-testing`(`PBT-09` 프레임워크 확정) 기술 결정 문서화 필요.
- [ ] NFR Design - EXECUTE
  - **근거 (Rationale)**: 보안 헤더·로깅·타임아웃·지수 백오프·복원력 테스트(`RESILIENCY-14`) 패턴 설계 필요.
- [ ] Infrastructure Design - EXECUTE
  - **근거 (Rationale)**: Cloud Run 리비전 설정, Firestore `rate_limits` 규칙, GitHub Actions CI, 외부화 서명 설정 명세 필요.
- [ ] Code Generation - EXECUTE (ALWAYS)
  - **근거 (Rationale)**: 4개 Unit의 리팩터링 코드, 보안/복원력 강화 코드, 예시 기반 단위·통합 테스트 및 PBT 생성 필요.
- [ ] Build and Test - EXECUTE (ALWAYS)
  - **근거 (Rationale)**: 모든 단위·통합·Firestore 규칙·PBT 테스트 및 빌드 검증 실행 필수.

### 🟡 OPERATIONS PHASE
- [ ] Deployment Pipeline - SKIP
  - **근거 (Rationale)**: CI 워크플로우와 배포/롤백 런북은 Infrastructure Design 및 Code Generation에 포함하며, 실제 원격 배포 파이프라인 실행은 사용자 요청 범위("test까지 진행") 외.
- [ ] Environment Provisioning - SKIP
  - **근거 (Rationale)**: 기존 Cloud Run 및 Firebase 프로젝트가 이미 프로비저닝되어 있으며 로컬 테스트까지가 이번 범위.
- [ ] Deployment Execution - SKIP
  - **근거 (Rationale)**: 운영 환경 배포 실행은 별도 명시적 사용자 확인이 필요한 외부 영향 작업이며 이번 범위는 Build and Test까지임.
- [ ] Observability Setup - SKIP
  - **근거 (Rationale)**: 구조화 로깅·헬스체크 구현과 경보 기준 문서화를 Construction에서 완료하며, GCP 콘솔 실알람 적용은 배포 시 수행.
- [ ] Incident Response - SKIP
  - **근거 (Rationale)**: 경량 장애 대응 및 COE 절차는 NFR Design/Infrastructure Design 산출물에 포함.
- [ ] Performance Validation - SKIP
  - **근거 (Rationale)**: 실환경 부하 테스트는 운영 배포 이후 단계이며, Build and Test의 기능·통합·PBT 검증으로 충분.
- [ ] Feedback & Optimization - SKIP
  - **근거 (Rationale)**: 아직 신규 버전의 운영 데이터가 없음.

## 패키지 변경 순서 (Brownfield)
1. **Unit 1: `admin-web`** (Critical Path) — 중앙 REST API 계약, `firestore.rules`, 분산 스로틀링, 보안 헤더, 헬스체크, 웹 SPA 분리 및 Node.js 단위/통합/PBT 테스트
2. **Unit 2: `app`** — 학습 런처 순수 Java 도메인 모듈(`PinHasher`, `TimePolicyCalculator`, `RemoteCommandParser`) + `KioskLogger` + `MainActivity` 분리 + HTTPS/타임아웃/백오프 + JVM 단위/PBT 테스트
3. **Unit 3: `admin-app`** — 관리자 앱 `AdminInputValidator` + `AdminApiClient` + `AdminPrefsStore` + `AdminDialogs` + `KioskLogger` 분리 + JVM 단위/PBT 테스트
4. **Unit 4: `deployment-scripts`** — `build_apk.sh` / `admin-app/build_apk.sh` 서명·URL 외부화(fail-closed), `.gitignore`, GitHub Actions CI 워크플로우 및 경량 변경 관리/COE 문서

## 성공 기준
- 4개 Unit 전체 리팩터링·보안·복원력 구현 완료
- Node.js 단위/HTTP 통합/Firestore 규칙/`fast-check` PBT 100% 통과
- Java 8 순수 도메인 로직 단위/PBT 100% 통과
- `app/`·`admin-app/` 기존 CLI 빌드 호환성 및 `devices/{deviceId}` 스키마 호환성 100% 유지
- `security-baseline`, `resiliency-baseline`, `property-based-testing` 차단성 미준수 0건
