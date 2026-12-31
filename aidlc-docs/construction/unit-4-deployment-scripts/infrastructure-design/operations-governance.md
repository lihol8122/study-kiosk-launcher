# 운영 거버넌스, 변경 관리, 롤백 및 장애 대응 런북 (`unit-4-deployment-scripts`)

## 1. 경량 변경 관리 프로세스 (`RESILIENCY-03`, Q10 `B`)
1. 모든 운영 변경은 PR로 제출하며 변경 범위, 롤백 대상 버전(Cloud Run 리비전명 또는 이전 APK 버전 태그), 테스트 결과를 기재한다.
2. `.github/workflows/ci.yml`의 전체 테스트(Node.js 단위/통합/PBT + Java 단위/PBT + 보안 점검)가 100% 통과해야 머지한다.
3. 배포 직후 `/healthz` (200) 및 `/readyz` (200)와 학습 기기 1대 동기화(`/api/device/sync`)를 검증한다.

## 2. 배포 및 버전 고정 롤백 런북 (`RESILIENCY-04`, `RESILIENCY-13`, Q12 `A`, Q13 `B`)
- **Cloud Run Rolling 배포**:
  ```bash
  gcloud run deploy study-kiosk-admin \
    --source ./admin-web \
    --region asia-southeast1 \
    --min-instances 0 --max-instances 10 --concurrency 80 --timeout 30
  ```
- **Cloud Run 즉시 롤백 (RTO <= 30분)**:
  ```bash
  gcloud run services update-traffic study-kiosk-admin \
    --region asia-southeast1 \
    --to-revisions <PREVIOUS_HEALTHY_REVISION>=100
  ```
- **Firestore 백업 및 복원 (RPO <= 24시간, `RESILIENCY-12`)**:
  - 일일 자동 스케줄 백업(보존 30일, 저장 시 Google 관리형 암호화). 장애 시 `gcloud firestore databases restore`로 `study-kiosk-db` 복원 후 `/readyz` 검증.
- **Android APK 롤백**: `releases/`의 직전 검증 APK를 `install.bat` 또는 `adb install -r -d <prev.apk>`로 재설치.

## 3. 경량 장애 대응 및 COE 템플릿 (`RESILIENCY-15`, Q15 `B`)
1. **감지**: Cloud Logging 경보(`event="auth_failure"` 5분 내 20건 이상, 5xx 오류율 > 5%, `/readyz` 503 지속).
2. **격리·복구**: 위 Cloud Run 리비전 롤백 명령으로 즉시 직전 정상 리비전 전환 → `/healthz` · `/readyz` 확인.
3. **COE (Correction of Errors) 기록**: 발생 시각, 영향 범위(학습 기기 오프라인 동작 여부 확인), 근본 원인(5-Why), 재발 방지 액션(회귀 테스트 추가)을 문서화해 다음 AI-DLC 사이클 입력으로 연결한다.
