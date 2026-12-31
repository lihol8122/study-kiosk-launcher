# Application Design 통합 문서 (Application Design Summary)

본 문서는 `study-kiosk-launcher`의 상위 수준 아키텍처 설계를 통합 요약한다. 상세 내용은 개별 산출물을 참조한다:
- 컴포넌트 정의: `aidlc-docs/inception/application-design/components.md`
- 메서드 시그니처: `aidlc-docs/inception/application-design/component-methods.md`
- 서비스 오케스트레이션: `aidlc-docs/inception/application-design/services.md`
- 의존성 매트릭스 및 DAG: `aidlc-docs/inception/application-design/component-dependency.md`

## 핵심 설계 원칙
1. **순수 도메인 분리**: Android 프레임워크(`android.*`)와 Express/Firestore I/O에서 순수 비즈니스·보안 로직을 분리해 JVM 및 Node.js에서 빠른 단위·속성 기반 테스트(PBT)가 직접 실행되도록 한다.
2. **하위 호환성 보존**: 기존 Android CLI 빌드(`javac --release 8`, 외부 라이브러리 0개)와 Firestore `devices/{deviceId}` 스키마를 100% 보존한다.
3. **심층 방어 (`SECURITY-11`)**: 클라이언트 입력 검증 + 서버 입력 검증 + `firestore.rules` 스키마/권한 검증 + 분산 스로틀링 + PBKDF2 솔트 해시 + HTTPS 강제 + 엄격 CSP의 다계층 보안을 적용한다.
4. **비순환 의존 (`AD-2`)**: 모든 컴포넌트 및 모듈 간 의존성은 단방향 비순환 그래프(DAG)를 유지한다.
