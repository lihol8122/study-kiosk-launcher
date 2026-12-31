# Unit 1 NFR Design (`unit-1-admin-web`)

## 적용 패턴
1. **Strategy 패턴 (`RateLimitStore`)**: `FirestoreRateLimitStore`(운영 Cloud Run 멀티 인스턴스용 트랜잭션 저장소)와 `InMemoryRateLimitStore`(로컬/테스트용)를 동일 비동기 인터페이스로 교체 가능하게 설계.
2. **Dependency Injection Factory (`createApp`)**: `db`, `auth`, `rateLimiter`, `config`, `logger`, `nowFn`을 주입받아 실서버와 통합 테스트가 동일한 Express 라우팅·미들웨어 체인을 실행.
3. **Fail-Closed Error Boundary**: 모든 비동기 라우트 오류를 `errorHandlerMiddleware`로 전달하고, JSON 파싱 오류(400)·본문 초과(413)와 서버 오류(500)를 구분해 내부 구현을 노출하지 않음.
4. **Timeout Race Pattern (`/readyz`)**: `Promise.race([dbProbe(), timeout(3000)])`로 Firestore 지연 시 무한 대기를 차단.
5. **Strict CSP Static Separation**: `public/index.html`에서 모든 `<style>`과 `<script>`를 `public/styles.css`, `public/app.js`로 분리하여 `unsafe-inline` 없는 CSP 준수.

## 복원력 테스트 방식 결정 (`RESILIENCY-14`)
- 사용자 위임(권장안): **선택지 C (Operations phase로 미룸)** — 설계 시점에 DR/장애 시나리오(Firestore 타임아웃 → `/readyz` 503 전환, Cloud Run 이전 리비전 롤백, 다중 인스턴스 동시 429 스로틀링 검증)를 문서화하고, 단위/통합 테스트에서 `/readyz` 타임아웃 및 429 차단 동작을 자동 검증한다.
