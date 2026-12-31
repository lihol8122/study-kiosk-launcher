# Unit 1 NFR Requirements (`unit-1-admin-web`)

## 보안 NFR (`SECURITY-01` ~ `SECURITY-15`)
- `SECURITY-03`: JSON 구조화 로깅 + 민감 정보(`pairingCode`, `pin`, `authorization`, `token`) 재귀 마스킹.
- `SECURITY-04`: `Content-Security-Policy` (`default-src 'self'; script-src 'self' https://www.gstatic.com; style-src 'self'; connect-src 'self' https://*.googleapis.com https://*.firebaseio.com https://*.firebaseapp.com https://identitytoolkit.googleapis.com https://securetoken.googleapis.com; frame-src https://www.openstreetmap.org https://*.firebaseapp.com; img-src 'self' data: https:; frame-ancestors 'none'`), `Strict-Transport-Security: max-age=31536000; includeSubDomains`, `X-Content-Type-Options: nosniff`, `X-Frame-Options: DENY`, `Referrer-Policy: strict-origin-when-cross-origin`.
- `SECURITY-05`: `express.json({ limit: '256kb' })`, 전용 검증 모듈(`validators.js`), `sanitizeCommand` 허용 목록 검증.
- `SECURITY-06`, `SECURITY-08`: `firestore.rules`에서 `rate_limits/{key}` 전면 거부(`allow read, write: if false`), 기존 `devices/{deviceId}` 소유자 검증·불변 필드 유지, `/api/admin/claim` Firebase ID 토큰 매 요청 검증.
- `SECURITY-09`, `SECURITY-15`: `app.disable('x-powered-by')`, fail-closed 전역 오류 처리기(스택 트레이스 비노출, `requestId` 반환).
- `SECURITY-10`: `package-lock.json` / `bun.lock` 고정, `npm audit` CI 검증.

## 복원력 NFR (`RESILIENCY-05`, `06`, `09`, `10`)
- `/healthz` (shallow, 200 OK), `/readyz` (deep, Firestore 3,000 ms 타임아웃, 실패 시 503).
- Graceful shutdown (`SIGTERM`/`SIGINT` 수신 시 신규 요청 차단 후 종료).

## 기술 스택 및 PBT 프레임워크 결정 (`PBT-09`)
- **테스트 실행기**: Node.js 24 내장 `node:test` + `node:assert/strict` (외부 런타임 부담 최소화, 표준 호환).
- **JavaScript PBT 프레임워크**: `fast-check` (`devDependencies`에 추가) — 도메인 전용 생성기(`fc.record`, `fc.stringMatching`), 자동 축소(shrinking), seed 재현(`FC_SEED` 환경변수 지원 및 실패 시 seed 출력) 완비.
- **비교 근거**: `fast-check`는 Node `node:test`와 별도 어댑터 없이 네이티브 통합되며 `PBT-07`, `PBT-08`, `PBT-09` 모든 요구사항을 충족한다.
