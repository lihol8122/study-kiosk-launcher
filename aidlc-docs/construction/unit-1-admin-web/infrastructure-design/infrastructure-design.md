# Unit 1 Infrastructure Design (`unit-1-admin-web`)

- **호스팅**: Google Cloud Run (`asia-southeast1`, 단일 리전 멀티 존, `K_SERVICE` 감지 시 `0.0.0.0:$PORT` 바인딩)
- **자동 확장 한도 (`RESILIENCY-09`)**: `--min-instances=0`, `--max-instances=10`, `--concurrency=80`, `--timeout=30s`
- **상태 점검 (`RESILIENCY-06`)**: Liveness probe `GET /healthz`, Startup/Readiness probe `GET /readyz`
- **데이터베이스**: Cloud Firestore (`dulcet-booth-s5p7n`, `study-kiosk-db`, 단일 리전 멀티 존, 저장 시 Google 관리형 암호화, 일일 자동 스케줄 백업 30일 보존)
- **보안 규칙**: `admin-web/firestore.rules` — `devices/{deviceId}` 기존 스키마 유지 + `rate_limits/{key}` 클라이언트 읽기/쓰기 전면 거부
- **로그 및 경보 (`SECURITY-02`, `SECURITY-14`)**: Cloud Run 요청 로그 + stdout JSON 구조화 로그 → Cloud Logging(보존 기간 >= 90일), 인증 실패(`event="auth_failure"`) 5분 내 20회 이상 시 경보
- **배포/롤백 (`RESILIENCY-04`)**: Cloud Run 신규 리비전 Rolling 배포, 장애 시 `gcloud run services update-traffic --to-revisions=<PREV_REV>=100`으로 즉시 롤백
