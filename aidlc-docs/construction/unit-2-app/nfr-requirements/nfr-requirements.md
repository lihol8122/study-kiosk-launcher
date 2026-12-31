# Unit 2 NFR Requirements & Design (`unit-2-app`)

## 보안 & 복원력 NFR
- `SECURITY-01`: `TimePolicyCalculator.isAllowedServerUrl()`로 `https://`만 허용, 기본 서버 URL을 `R.string.default_server_url`로 외부화.
- `SECURITY-03`, `SECURITY-15`: `KioskLogger` 도입으로 `app/` 전역 무음 `catch (Exception ignored) {}` 0건 달성, 로그 출력 전 PIN/페어링 코드 마스킹.
- `SECURITY-12`: `PinHasher` PBKDF2-HMAC-SHA256 100,000회 + 16바이트 랜덤 솔트 + 상수 시간 비교.
- `RESILIENCY-10`: `CloudSyncManager` HTTP 연결 8,000 ms / 읽기 10,000 ms 타임아웃, `finally` 해제, 연속 실패 지수 백오프(20초~300초), 오프라인 시 로컬 캐시 정책 유지.

## Java 8 테스트 & PBT 프레임워크 결정 (`PBT-09`, `CON-01`)
- `CON-01`(순수 Android SDK CLI 빌드, Gradle/외부 JAR 미사용)을 100% 준수하기 위해, 프로덕션 소스는 JDK 8 표준 라이브러리만 사용하고 `app/test/`에 자체 경량 **Seed 기반 재현 + 자동 축소(shrinking) PBT 엔진 (`SimplePbt.java`)**을 구현하여 `javac --release 8` + `java`로 즉시 실행 가능하게 구성한다.
- 실패 시 seed(`PBT_SEED` 환경변수로 결정적 재현 가능)와 축소된 최소 반례를 표준 오류로 출력한다 (`PBT-07`, `PBT-08`, `PBT-09`, `PBT-10`).
