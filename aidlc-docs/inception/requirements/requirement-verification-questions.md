# 요구사항 확인 질문 (Requirements Verification Questions)

`study-kiosk-launcher`의 이번 AI-DLC 작업 범위와 요구사항을 명확히 하기 위해 아래 질문에 답해 주세요.
각 질문의 `[Answer]:` 태그 뒤에 선택지 문자(예: `A`)를 적어 주세요. 맞는 선택지가 없거나 구체적인 기능·요구사항을 직접 적고 싶다면 마지막 선택지(`Other`)를 고르고 `[Answer]:` 뒤에 내용을 덧붙여 주세요.

## Question 1
이번 AI-DLC 사이클에서 `study-kiosk-launcher`에 수행하려는 핵심 작업 유형은 무엇입니까?

A) 새 기능 추가 (예: 학습 리포트/통계, 요일별 시간표, 원격 관리 기능 확장 등)

B) 코드 품질 개선 및 자동화 테스트 구축 (단위/통합 테스트 추가, 거대 클래스 리팩터링, CI 검증)

C) 보안 및 안정성 강화 (솔트 해시 PIN, Cloud Run 분산 스로틀링, 서명 키/URL 설정 외부화, 예외 로깅 개선 등)

D) 기존 기능 개선 또는 버그 수정 (동기화, 타이머/오버레이, 링크차단, UI/UX 개선 등)

E) Other (please describe after [Answer]: tag below)

[Answer]: C

## Question 2
이번 작업에서 변경하려는 대상 컴포넌트 범위는 어디입니까?

A) `app/` (학습 기기용 Android 런처 APK) 중심

B) `admin-app/` (원격 관리자 Android APK) 중심

C) `admin-web/` (Express REST API 백엔드 및 Firebase 관리자 웹 대시보드) 중심

D) 전체 시스템 (`app/`, `admin-app/`, `admin-web/`, `deployment-scripts` 포함)

E) Other (please describe after [Answer]: tag below)

[Answer]: D

## Question 3
가장 우선적으로 해결하거나 추가하고 싶은 핵심 항목은 무엇입니까? (구체적인 기능 명세나 복수 항목이 있다면 Other에 자유롭게 적어 주세요.)

A) `admin-web/server.js` 및 `KioskManager` 등 핵심 비즈니스 로직에 대한 자동화 테스트 스위트 구축

B) 보안·운영 취약점 보완 (PIN 해시 솔트 적용, 무음 예외 로깅 보강, 하드코딩 설정 외부화 등)

C) 학습 사용량 리포트/요일별 스케줄 등 신규 학습 관리 기능 추가

D) 거대 파일(`app/.../MainActivity.java`, `admin-web/public/index.html`, `admin-app/.../MainActivity.java`) 구조 분리 및 리팩터링

E) Other (please describe after [Answer]: tag below)

[Answer]: D

## Question 4
빌드·배포 및 호환성 측면에서 반드시 유지해야 할 제약 조건은 무엇입니까?

A) 기존 순수 Android SDK CLI 빌드(`build_apk.sh`, Gradle/외부 라이브러리 미사용, minSdk 23 / targetSdk 34) 및 기존 Firestore 스키마(`devices/{deviceId}`) 완전 호환 유지

B) `admin-web`은 테스트 도구·패키지 추가 자유, Android 앱(`app/`, `admin-app/`)만 기존 CLI 빌드 호환 유지

C) 필요 시 빌드 시스템 변경(예: Gradle 도입)이나 Firestore 스키마 마이그레이션 허용

D) Other (please describe after [Answer]: tag below)

[Answer]: A

## Question 5
이번 작업의 완료 기준(검증 및 테스트 수준)은 어느 정도를 원하십니까?

A) 핵심 로직 단위 테스트 통과 + 기존 빌드(`build_apk.sh`, `admin-web` 서버 기동) 정상 확인

B) 단위 테스트 + API/Firestore 규칙 통합 테스트 통과 + 코드 품질·보안 점검 통과

C) 설계 및 문서화 중심 (코드 변경 최소화 또는 단계적 적용)

D) Other (please describe after [Answer]: tag below)

[Answer]: B

## Question 6: 보안 확장 (Security Extensions)
이 프로젝트에 보안 확장 규칙을 강제할까요?

A) 예 — 모든 SECURITY 규칙을 차단성 제약으로 강제 (운영 수준 애플리케이션에 권장)

B) 아니요 — 모든 SECURITY 규칙 건너뜀 (PoC, 프로토타입, 실험 프로젝트에 적합)

X) Other (please describe after [Answer]: tag below)

[Answer]: A

## Question 7: 복원력 확장 (Resiliency Extensions)
이 프로젝트에 복원력 기준 (resiliency baseline) 을 적용할까요?

**이 확장이 하는 일.** 활성화하면 복원력 있는 시스템을 만들기 위한 **방향 제시용 · 설계 단계 모범 사례** 묶음을 적용합니다. 이 모범 사례는 **AWS Well-Architected Framework (Reliability Pillar)** 와 복원력 검토 지침에서 가져온 것입니다. 요구사항 · 설계 · 코드를 장애 허용 (fault tolerance), 고가용성, 관측 가능성 (observability), 복구 가능성 쪽으로 이끌며, 비즈니스 목표, 변경 관리, 관측 가능성, 고가용성, 재해 복구, 지속적 개선에 걸친 15개 실천 영역을 다룹니다.

**이 확장이 하지 않는 일.** 활성화해도 워크로드가 운영 환경에 바로 투입 가능한 상태 (production-ready) 가 되지는 **않으며**, 어떤 가용성 · RTO · RPO 목표도 인증하거나 보장하지 않습니다. 좋은 복원력 결정을 초기에 잡아 주는 **출발점**일 뿐이며, 완성된 시스템에 대한 정식 **AWS Well-Architected Review** 를 대신하지 않습니다.

결과물은 이후 보완 · 검증해 나갈, 근거 있는 **복원력 태세 초안**으로 다루십시오. 완성된 결과나 운영 인증을 받은 결과가 아닙니다.

A) 예 — 복원력 기준을 방향 제시용 모범 사례 및 설계 단계 지침으로 적용 (비즈니스 핵심 워크로드에 권장. 운영 개시 전에 검증 · 강화할 수 있는, 근거 있는 출발점)

B) 아니오 — 복원력 기준 생략 (신뢰성보다 빠른 반복이 중요한 PoC, 프로토타입, 실험 프로젝트에 적합)

X) Other (please describe after [Answer]: tag below)

[Answer]: A

## Question 8: 속성 기반 테스트 확장 (Property-Based Testing Extension)
이 프로젝트에 속성 기반 테스트 (PBT) 규칙을 강제할까요?

A) 예 — 모든 PBT 규칙을 차단성 제약으로 강제 (비즈니스 로직, 데이터 변환, 직렬화, 상태를 가진 구성요소가 있는 프로젝트에 권장)

B) 부분 — 순수 함수와 직렬화 왕복 (round-trip) 에만 PBT 규칙 강제 (알고리즘 복잡도가 낮은 프로젝트에 적합)

C) 아니요 — 모든 PBT 규칙 건너뜀 (단순 CRUD 애플리케이션, UI 전용 프로젝트, 중요한 비즈니스 로직이 없는 얇은 통합 계층에 적합)

X) Other (please describe after [Answer]: tag below)

[Answer]: A


## Question 9: RTO/RPO 목표와 재해 복구 전략 (RESILIENCY-02)
목표 복구 시간 (RTO) 과 목표 복구 시점 (RPO) 은 어느 정도입니까? 이 값에 따라 알맞은 재해 복구 전략과 인프라 이중화 수준이 정해집니다.

A) RPO/RTO: 수 시간 — Backup & Restore 전략. 최저 비용 ($). 데이터는 백업, 서비스는 미배포. 장애 시 IaC 로 재배포하고 백업에서 복원. 핵심이 아닌 워크로드에 적합.

B) RPO/RTO: 수십 분 — Pilot Light 전략. 비용: $$. 데이터는 실시간 유지, 서비스는 대기. 인프라는 배포되어 있으나 실행되지 않으며, failover 시 확장. 중요한 워크로드에 적합.

C) RPO/RTO: 수 분 — Warm Standby 전략. 비용: $$$. 데이터는 실시간 유지, 서비스는 축소 용량으로 실행. failover 시 확장. 비즈니스 핵심 애플리케이션에 적합.

D) RPO/RTO: 거의 실시간 — Multi-site Active/Active 전략. 최고 비용 ($$$$). 데이터 실시간 유지, 여러 리전에서 서비스 동시 운영. 미션 크리티컬, 무중단 요구사항에 적합.

E) N/A — 단일 리전 배포로 충분, 리전 간 DR 불필요. 한 리전 안의 멀티 존 가용성에 의존.

X) Other (please describe after [Answer]: tag below)

[Answer]: E

## Question 10: 변경 관리 프로세스 (RESILIENCY-03)
이 워크로드의 운영 환경 변경은 어떻게 관리해야 합니까? AI-DLC 는 프로세스를 새로 만들지 않고 답변에 맞춰 설계합니다.

A) 기존 조직 변경 관리 프로세스 사용 — 이름 / 도구를 알려 주십시오 (예: ServiceNow, Jira Change, 사내 CAB). AI-DLC 가 이를 참조하고, 배포 산출물이 그 프로세스 (변경 기록, 승인 관문) 에 맞도록 합니다.

B) 아직 정식 프로세스 없음 — AI-DLC 가 팀이 도입할 가벼운 변경 관리 프로세스 (변경 기록 + 승인 + 롤백 메모) 를 제안.

C) N/A — 이 워크로드는 정식 변경 관리 대상에서 제외 (예: 내부 도구). 제외 근거를 문서화.

X) Other (please describe after [Answer]: tag below)

[Answer]: B

## Question 11: CI/CD 및 배포 도구 (RESILIENCY-04)
이 워크로드는 어떤 CI/CD 도구와 배포 프로세스를 사용해야 합니까?

A) 기존 CI/CD 파이프라인 사용 — 도구를 알려 주십시오 (예: GitHub Actions, GitLab CI, Jenkins, CodePipeline). AI-DLC 가 이와 호환되는 산출물을 만듭니다.

B) 파이프라인 없음 — AI-DLC 가 선택된 IaC 와 런타임에 맞는 CI/CD 파이프라인 정의를 제안.

X) Other (please describe after [Answer]: tag below)

[Answer]: B

## Question 12: 롤백 방식 (RESILIENCY-04)
실패한 운영 배포는 어떻게 롤백해야 합니까?

A) 이전 IaC / 산출물 버전 재배포 (버전 고정 롤백)

B) Blue/green 으로 이전 환경으로 되돌려 전환

C) 상태 / 지표 악화 시 canary 자동 롤백

D) 데이터베이스를 고려한 롤백 필요 (스키마 / 데이터 마이그레이션 되돌리기) — 별도 명시적 설계 대상으로 표시

E) 조직의 기존 롤백 절차 사용 — 참조 자료를 알려 주십시오

X) Other (please describe after [Answer]: tag below)

[Answer]: A

## Question 13: 배포 방식 (RESILIENCY-04)
이 워크로드의 위험 수준에 허용 가능한 배포 전략은 무엇입니까?

A) Direct / in-place (최저 비용, 영향 범위 최대) — 핵심이 아닌 워크로드에 허용

B) Rolling (인스턴스를 점진적으로 교체)

C) Blue/green (무중단 전환, 비용 높음)

D) Canary (자동 롤백을 갖춘 점진적 트래픽 이동)

X) Other (please describe after [Answer]: tag below)

[Answer]: B

## Question 14: 리전 구성 (RESILIENCY-08)
이 워크로드에 멀티 리전 배포가 필요합니까, 아니면 멀티 존 이중화를 갖춘 단일 리전으로 충분합니까?

A) 단일 리전, 멀티 존 — 존 장애는 견디지만 리전 전체 장애는 견디지 못함. 비용 낮음. (RTO/RPO 선택지 A/B/E 와 대응.)

B) 멀티 리전 active-passive — failover 로 리전 장애를 견딤. 비용 높음. (리전 간 Warm Standby / Pilot Light 와 대응.)

C) 멀티 리전 active-active — 중단 없이 리전 장애를 견딤. 최고 비용. (Active/Active 와 대응.)

X) Other (please describe after [Answer]: tag below)

[Answer]: A

## Question 15: 장애 대응 프로세스 (RESILIENCY-15)
이 워크로드의 운영 장애는 어떻게 처리합니까?

A) 기존 장애 대응 프로세스 사용 — 참조 자료를 알려 주십시오 (예: PagerDuty 런북, 사내 IR / 당직 프로세스). AI-DLC 가 경보와 런북을 그에 맞춥니다.

B) 정식 프로세스 없음 — AI-DLC 가 도입할 가벼운 장애 대응 및 오류 교정 (Correction of Errors, COE) 프로세스를 제안.

X) Other (please describe after [Answer]: tag below)

[Answer]: B
