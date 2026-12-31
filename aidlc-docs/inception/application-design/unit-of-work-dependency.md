# Unit 의존성 매트릭스 (Unit of Work Dependency)

| 실행 순서 | Unit | 선행 의존 Unit | 의존 유형 | 순환 여부 |
|---|---|---|---|---|
| 1 | `unit-1-admin-web` | 없음 | API 계약 및 Firestore 규칙 제공자 | 없음 |
| 2 | `unit-2-app` | `unit-1-admin-web` | `/api/device/sync` 계약 및 HTTPS 정책 | 없음 |
| 3 | `unit-3-admin-app` | `unit-1-admin-web` | `/api/admin/*` 계약 및 HTTPS 정책 | 없음 |
| 4 | `unit-4-deployment-scripts` | `unit-1-admin-web`, `unit-2-app`, `unit-3-admin-app` | 빌드/테스트/CI 오케스트레이션 | 없음 |

- **순환 의존 검증 (`UG-2`)**: 순환 의존 0건 (엄격 DAG).
- **진행 순서 검증 (`UG-3`)**: 의존하는 Unit이 항상 선행 Unit 뒤에 배치됨 (`unit-1` → `unit-2` → `unit-3` → `unit-4`).
