# 스프린트 로그 - 2

도서관 좌석 예약 시스템 · Sprint 2 · 김지유 / 202402663

## 1. 스프린트 목표 및 완료 현황

학생의 예약 취소에 사유를 남기고, 관리자가 좌석 통계를 조회하고 사용자 권한과 시험 기간 예약 한도를 운영할 수 있게 하는 것이 담당 범위의 목표였다.

| US | 담당 범위 | SP | 구현 및 검증 현황 |
| --- | --- | ---: | --- |
| US-10 | 취소 사유 선택 | 1 | 구현 완료. PATCH 및 DELETE 호환 경로 검증. 취소 SQL의 사유·주체 저장, 체크인 대기 경계, 노쇼 불변 확인 |
| US-14 | 좌석 사용 통계 | 3 | 구현 완료. 손계산 비교, 기간·구간 경계, 무자료·분모 0, SQL 상태 필터, 관리자 접근 규칙 검증 |
| US-17 | 관리자 권한 부여·회수 | 2 | 구현 완료. 부여·회수·반복·대상 상태와 관리자 보호, 기존 JWT 차단, 교차 회수 검증 |
| US-18 | 시험 기간 예약 정책 | 5 | 구현 완료. 설정 저장·재조회, 이용일 경계, 새 예약 적용, 기존 예약과 운영 속성 보존 검증 |
| 합계 | 담당 범위 | 11 | 로컬 구현 및 아래 자동 검증 완료. 팀 AC 확인과 Oracle 데모 대기 |

`origin/temp`를 새로 가져와 `4c670d3`을 기준으로 사용했다. 최신 브랜치는 이전 `us06-us09`의 후속 학생 취소, 관리자 화면, QR, 계정 잠금·노쇼 작업을 포함한다. 미추적 `.gitignore`가 있는 기존 작업 트리를 유지하고 별도 작업 트리를 사용했다.

### 검증 기록

저장소에 빌드 매니페스트·프런트엔드 진입 HTML이 없다. 제출 전 재검증은 Java 21, Maven 3.9.12, 임시 **Spring Boot 3.5.11** 환경에서 수행했다. 설계서의 **Spring Boot 4.x** 및 팀 실제 실행 환경에서의 검증은 별도이며 팀 실행 버전은 확인 대기다. 프런트엔드는 `/tmp/seat-s2-web`에 의존성과 Vite 6.4.6 검증용 진입 HTML·자동 JSX 런타임 설정을 두었다. JUnit의 `Sprint2JdbcApiTest` 실행은 H2 테스트 의존성과 `-Dseat.sprint2.jdbc=true`를 사용한다. 이 테스트는 H2 Oracle 호환 모드의 메모리 DB에 테스트 스키마를 새로 만들고 실제 Spring MVC·보안·JDBC 코드를 호출한다.

| 제출 전 재실행 명령 | 결과 |
| --- | --- |
| `/tmp/apache-maven-3.9.12/bin/mvn -o -B -ntp -f /tmp/seat-s2-submission-java/pom.xml -Dmaven.repo.local=/tmp/seat-s2-m2 -Dseat.sprint2.jdbc=true -DargLine=-javaagent:/tmp/seat-s2-m2/org/mockito/mockito-core/5.17.0/mockito-core-5.17.0.jar test` | 새 임시 빌드 경로에서 재컴파일. JUnit 96건 중 86건 통과, 실패·오류 0건, Oracle 전용 10건 건너뜀. 기존 회귀 및 H2 통합 3건 포함 |
| `PYTHONDONTWRITEBYTECODE=1 python3 -m unittest discover -s demo/tests -v` | SQLite SQL 검증 4건 통과 |
| `/tmp/seat-s2-web/node_modules/.bin/vite build /tmp/seat-s2-web/app` | 제출본 프로덕션 빌드 성공. Vite가 500 kB 초과 번들 경고를 출력함 |
| `PLAYWRIGHT_BROWSERS_PATH=/tmp/seat-s2-web/browsers node /tmp/seat-s2-web/smoke-submission.mjs` | Chromium 합성 API 화면 검증 통과. 통계 열 제목과 실제 체크인 전 대기 시간 포함 안내를 확인 |
| `java -cp .:antlr.jar ParseV3 /tmp/seat-sprint2/demo/db/migrations/V3__reservation_policies_and_role_guard.sql` | 임시 ANTLR PL/SQL 문법 검사 통과 |
| `python3 /tmp/seat-s2-antlr/extract-v3.py` 뒤 `java -cp /tmp/seat-s2-m2/com/h2database/h2/2.3.232/h2-2.3.232.jar V3SeedCheck.java` | V3에서 추출한 CREATE·MERGE를 H2 Oracle 모드에서 실행. 초기 행 삽입과 시드 재실행 시 변경된 시험 정책·잠금 행 보존 확인 |
| `git diff --check` | 통과 |

ANTLR과 H2의 V3 점검 범위는 문법·추출 SQL이다. Oracle 데이터 사전 조회의 동작은 Oracle 환경에서 검증해야 한다. 접속 설정이 지정되지 않아 Oracle 통합 테스트, V3 신규 적용·재실행·비호환 구조 거절, 팀 Oracle과 Vite 프록시를 연결한 실계정 데모가 남아 있다. 적용할 때는 팀 적용 이력을 확인해 미적용 파일만 V1 → V2 → V3 순으로 실행한다. V1의 누락 열 보완, V2의 NULL 값 보정, V3의 구조 사전 검증과 누락 행 삽입은 [데모 문서](Sprint2-KimJiyu-demo.md)의 재실행 범위에서 구분했다.

## 2. AI 활용 요약

| 활용 목적 | 산출물 |
| --- | --- |
| 최신 팀 변경과 기존 실행 경로 확인 | 최신 `origin/temp` 비교, US-09 취소 범위·US-12 별도 경로·인증 세션 구조 조사 |
| 담당 기능 구현 | 학생 취소 사유, 좌석 통계, 역할 부여·회수, 시험 기간 정책과 예약 UI 연동 코드, Oracle V3 |
| 검증과 발표 준비 | 기존 회귀 및 신규 JUnit·MockMvc·H2·SQLite 검증, 프런트엔드 빌드, [개인 데모 절차](Sprint2-KimJiyu-demo.md) |

Sprint 2 예시 문서는 이 로그의 항목 순서를 확인하는 데 사용했다. 기능 요구와 완료 현황은 이번 저장소의 동작 및 이번 작업에서 실행한 결과를 기준으로 적었다.

## 3. AI 오류 대응 사례

| 항목 | 관찰 결과 |
| --- | --- |
| 상황 | 시험 정책 PUT의 첫 요청 DTO에서 예약 가능 일수를 Java `Integer`로 바로 역직렬화했다. |
| 잘못된 결과 | 기본 Jackson 설정에서 JSON의 `1.5`가 오류 대신 `1`로 변환돼, 서비스에서 정수 범위 검사만 하면 의도와 다른 한도가 저장될 수 있었다. |
| 발견 방법 | 정책 저장의 숫자 경계를 검토하면서 초기 DTO와 같은 타입을 Jackson 2.19.4의 `ObjectMapper`로 재현했다. `1.5`가 `1`로 변환되는 결과를 확인했다. |
| 수정 | `AdminExamPolicyController`에서 JSON의 정수 타입·범위와 활성 여부 타입을 확인한 후 서비스에 전달하도록 했다. |
| 재검증 결과 | `ExamPeriodPolicyTest.rejectsFractionalJsonLimits`가 HTTP 400과 저장소 호출 없음으로 통과했다. 유효한 정수 정책은 `Sprint2JdbcApiTest`에서 저장·재조회·예약 생성까지 검증했다. |

## 4. 팀 회고

아래는 이번 담당 작업에서 관찰한 내용이다. 팀 전체 회고와 개인 외 기여 사항은 팀에서 확인할 항목이다.

- 최신 팀 코드의 체크인 대기 취소, JWT 세션 검증, 예약 정책 인터페이스를 재사용해 기존 실행 경로를 유지할 수 있었다.
- 통계 데이터의 한계가 구현 범위를 결정했다. 체크인된 예약의 예정시간은 집계할 수 있다. 실제 체크인 전 대기 시간이 포함되며 실제 체류 시간과 과거 좌석 활성 상태는 이력에서 알 수 없다.
- 개발 환경과 설계 원문이 함께 제공되면 배포 스키마의 조건과 팀 AC를 직접 대조할 수 있다. 현재는 적용 순서와 확인 범위를 데모 문서에 기록했다.

## 5. 개인별 AI 활용 요약

| 이름 | 담당 US / 역할 | AI 활용 한 줄 요약 | AI 활용에 대한 자기평가 |
| --- | --- | --- | --- |
| 김지유 (202402663) | US-10·14·17·18 / 담당 개발 | 최신 코드 조사, 4개 기능 구현과 자동 검증, 개인 데모·로그 작성에 Codex를 사용 | 자기평가와 수동 인수 결과는 담당자 확인 대기 |

## 변경 파일

| 범위 | 신규·수정 파일과 이유 |
| --- | --- |
| US-10 | 신규 `CancellationReasonController`, `StudentCancellationReason`으로 학생 목록 제공. `ReservationController`, `ReservationHistoryController`, `ReservationService`, `ReservationRepository`의 정규·호환 경로에 공통 검증과 저장을 추가. `ReservationHistory.jsx/.css`에 선택과 안내 연결 |
| US-14 | 신규 `statistics/AdminSeatStatisticsController`, `SeatStatisticsService`, `SeatStatisticsRepository`, `AdminSeatStatistics.jsx`로 조회·집계·표시 구현 |
| US-17 | 신규 `AdminUserRoleController`, `AdminUserRoleService`, `AdminUserRoleRepository`, `AdminUserRoles.jsx`로 목록·역할·세션 변경 구현. `Member` 매핑에서 역할을 JDBC 변경에 맡겨 동시 JPA 쓰기의 덮어쓰기 방지 |
| US-18 | 신규 `AdminExamPolicyController`, `ExamPeriodPolicy`, `PolicyRepository`, `AdminExamPolicy.jsx`로 저장·조회 구현. 기존 `PolicyService`, `ReservationPolicyProperties`, `application.properties`에 DB 한도 우선순위 반영. `SeatService`, `SeatController`, `SeatReservation.jsx`에 선택 가능한 날짜와 시간 한도 연동 |
| 공통 | `SecurityConfig`는 학생 취소 사유 API를 학생 전용으로 연결하고 기존 관리자 URL 규칙을 재사용. `RequestDates`는 통계·시험 정책 날짜 검증을 공유. `libraryDate.js`는 화면의 서울 날짜를 계산. `AdminDashboard.jsx/.css`는 신규 관리자 메뉴와 폼·표 스타일을 추가 |
| DB | 신규 `V3__reservation_policies_and_role_guard.sql`은 V2의 사유 열 형식과 기존 정책·잠금 테이블의 열·자료형·키·CHECK를 검증한 뒤 누락 테이블과 초기 행을 추가. 비호환 구조에 명시적 오류 반환 |
| 테스트 | 신규 `CancellationApiTest`, `SeatStatisticsServiceTest`, `ExamPeriodPolicyTest`, `Sprint2JdbcApiTest`, `test_seat_statistics_sql.py`. 기존 `ReservationHistoryServiceTest`, `SeatServiceTest`, `SecurityRulesTest`, `test_reservation_sql.py`를 현재 계약에 맞춰 확장 |
| 문서 | 신규 `Sprint2-KimJiyu-demo.md`, `Sprint2-KimJiyu-log.md`에 API와 검증 절차·차이·미확정 정책 정리 |
