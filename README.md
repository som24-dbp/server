# 솜투두: 대학생 키우기 — server

> 2026 데이터베이스프로그래밍 (01) 06팀 **솜이사** 팀 프로젝트

솜투두의 **백엔드와 데이터베이스** 저장소입니다. 강의 MVC 예제(UserManager2) 구조를 바탕으로 REST API(JSON)를 제공합니다.
프론트엔드는 [som24-dbp/web](https://github.com/som24-dbp/web)에 있습니다.

## 기술 스택

- Java 21, Servlet (Jakarta), Apache Tomcat 11
- MVC: DispatcherServlet · RequestMapping · Controller (강의 예제 구조)
- DB: Oracle (학교 DB 팀 계정), JDBC (`JDBCUtil`)
- JSON 변환: Jackson
- 빌드: Maven

## 시작하기

### 필요한 것

- JDK 21
- Eclipse IDE for Enterprise Java and Web Developers
- Apache Tomcat 11
- SQL Developer (DB 확인용)

### 프로젝트 가져오기

1. `git clone https://github.com/som24-dbp/server.git`
2. Eclipse → `File > Import > Maven > Existing Maven Projects` → 클론한 폴더 선택
3. `src/main/resources/context.properties.example`을 복사해서 `context.properties` 만들기
4. `context.properties`에 팀 DB 계정 비밀번호 입력 (**이 파일은 커밋되지 않습니다**)
   - 구글 로그인을 쓰려면 `google.client.id`도 입력합니다. 비어 있으면 구글 로그인 API만 동작하지 않습니다. 값은 팀원에게 받거나 Google Cloud Console의 OAuth 클라이언트에서 확인합니다.
5. Servers 창에서 Tomcat 11에 프로젝트 추가 → Start
6. `http://localhost:8080/somtodo/` 접속 확인

### DB 만들기

`db/` 폴더의 스크립트를 SQL Developer에서 순서대로 실행합니다 (F5).

| 파일 | 내용 |
| --- | --- |
| `db/01_ddl.sql` | 테이블 · 시퀀스 · 뷰 · 인덱스 생성 |
| `db/02_test_data.sql` | 테스트 데이터 |

> 스키마를 바꿀 때는 Data Modeler 설계 파일을 먼저 고치고 DDL을 다시 생성해서 이 폴더에 반영합니다.

## 데이터베이스 (9개 테이블)

| 테이블 | 역할 |
| --- | --- |
| USER_INFO | 회원, 첫 설정, 레벨 · 포인트 · 연속 완료 일수 |
| CATEGORY | 개인 투두 카테고리 |
| TODO | 개인 투두 + 팀 작업 (`TEAM_ID`가 있으면 팀 작업, `USER_ID`는 소유자/담당자) |
| TEAM | 팀, 초대 코드, 팀장 |
| TEAM_MEMBER | 팀과 회원 연결 |
| DAILY_PLAN | 날짜별 계획, 휴식일, 확정 시각 |
| PLAN_ITEM | 계획에 담긴 작업, 당시 점수 · 중요 여부, 결과 |
| DAILY_REPORT | 하루 성적표 |
| TASK_PASS | 할 일 패스 요청과 응답 |

뷰 `V_TODO_PRIORITY`가 오늘(한국 시간) 기준 우선순위 점수를 계산합니다.

## API

- 모든 API는 `/somtodo/api/...` 아래에 있고 JSON으로 주고받습니다. (MVC 설계 v2 기준)
- 로그인 정보는 세션(`HttpSession`)으로 관리합니다. 로그인하지 않으면 `401`.
- 조회 필터는 query, ID는 path, 등록 · 수정 값은 JSON body로 보냅니다.
- 실패하면 상태 코드와 함께 `{ "code": "...", "message": "...", "details": {} }`를 돌려줍니다.
  - 입력 오류 `400`, 미인증 `401`, 권한 없음 `403`, 없는 ID `404`, 중복 · 상태 충돌 `409`

| 메서드 | URI | 설명 |
| --- | --- | --- |
| POST | `/api/users` | 회원가입 (email, password) |
| POST | `/api/auth/login` | 로그인 (밀린 날 자동 결산) |
| POST | `/api/auth/logout` | 로그아웃 |
| GET · POST | `/rest/user/google` | 구글 로그인 (nonce 발급 · ID 토큰으로 로그인) |
| GET | `/rest/user/google/start` → `/rest/user/google/callback` | 구글 리디렉션 로그인 |
| GET | `/api/users/me` | 내 정보 |
| PUT | `/api/users/me/setup` | 첫 설정 (nickname, characterType) |
| GET | `/api/home` | 레벨 · 포인트 · 오늘 계획 요약 · 받은 패스 수 |
| GET | `/api/todos` | 내 투두 목록 (keyword, categoryId, importance, status) |
| POST | `/api/todos` | 투두 등록 |
| PUT · DELETE | `/api/todos/{id}` | 투두 수정 · 삭제 |
| PATCH | `/api/todos/{id}/status` | 투두 상태 변경 |
| GET · POST | `/api/categories` | 카테고리 목록 · 등록 |
| PUT · DELETE | `/api/categories/{id}` | 카테고리 이름 변경 · 삭제 |
| GET | `/api/plans/today` | 오늘 계획 + 후보 |
| POST | `/api/plans/today/confirm` | 계획 확정 (todoIds) |
| POST | `/api/plans/today/items` | 확정 후 할 일 추가 (todoId) |
| POST · DELETE | `/api/plans/today/rest` | 휴식일 지정 · 취소 |
| POST | `/api/day/finish` | 하루 마치기 (결산) |
| GET | `/api/reports` | 성장 기록 |
| GET | `/api/reports/{date}` | 날짜별 성적표 |
| POST | `/api/reports/{date}/carry` | 미완료 이월 (itemIds) |
| GET · POST | `/api/teams` | 내 팀 목록 · 팀 만들기 |
| POST | `/api/teams/join` | 초대 코드로 참여 |
| GET | `/api/teams/{teamId}` | 팀 작업 · 진행 현황 · 팀원 |
| POST | `/api/teams/{teamId}/tasks` | 팀 작업 등록 (팀장) |
| PUT · DELETE | `/api/teams/{teamId}/tasks/{todoId}` | 팀 작업 수정 · 배정 · 삭제 (팀장) |
| PATCH | `/api/teams/{teamId}/tasks/{todoId}/status` | 팀 작업 상태 변경 (담당자) |
| POST | `/api/passes` | 패스 요청 (todoId, toUserId, message) |
| GET | `/api/passes?box=received` · `?box=sent` | 받은 · 보낸 요청 |
| GET | `/api/passes/{id}` | 요청 상세 |
| POST | `/api/passes/{id}/accept`, `/api/passes/{id}/reject` | 수락 · 거절 |

요청 · 응답 예시는 API를 구현할 때 아래에 추가해 주세요.

<!-- 예시
### POST /api/todos
요청
{ "title": "ERD 검토", "description": "", "importance": 4, "dueDate": "2026-11-30", "categoryId": 1 }
응답 201
{ "id": "23", "title": "ERD 검토", ... }
-->

## 폴더 구조

```
db/                     # DDL, 테스트 데이터
src/main/java/
  controller/           # DispatcherServlet, RequestMapping, *RestController
  model/
    domain/             # User, Todo, Team, DailyPlan, PlanItem, DailyReport, TaskPass ...
    dao/                # JDBCUtil, UserDAO, TodoDAO, TeamDAO, PlanDAO, ReportDAO, TaskPassDAO ...
    service/            # *Manager (비즈니스 로직)
src/main/resources/
  context.properties    # DB 접속 정보 (커밋 금지)
src/main/webapp/        # 배포 시 web 빌드 결과
```

## 협업 규칙

### 브랜치

- `main`: 항상 실행되는 상태 유지. **직접 push 금지**
- 작업 브랜치: `종류/작업내용`
  - 예: `feat/todo-api`, `feat/settlement`, `fix/pass-accept`, `db/add-team-table`

### 작업 순서

1. 작업 전 `git pull origin main`
2. 브랜치 만들기 → 작업 → 커밋
3. PR 올리기 → 팀원 1명 확인 → merge
4. merge된 브랜치는 삭제

### 커밋 메시지

```
feat: 계획 확정 API 추가
fix: 패스 수락 시 담당자 변경 안 되는 문제 수정
db: TEAM, TEAM_MEMBER 테이블 추가
refactor: TodoDAO 조회 쿼리 정리
docs: API 요청 예시 추가
```

### 주의

- `context.properties`(DB 비밀번호)는 절대 커밋하지 않습니다.
- DB 구조를 바꾸면 `db/` 스크립트와 이 README의 테이블 표를 같이 고칩니다.
- API를 추가 · 변경하면 이 README의 API 표를 같이 고칩니다.

## 팀원

| 이름 | 역할 |
| --- | --- |
| 황윤하 | 백엔드 |
| 조유진 | 백엔드 · 테스트 · 보고서 |
| 이예진 | DB |
| 안정현 | 프론트엔드 |
