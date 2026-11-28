# db

SQL Developer에서 팀 계정(somtodo)으로 접속한 뒤 번호 순서대로 F5로 실행합니다.

| 파일 | 내용 |
| --- | --- |
| `01_ddl.sql` | 테이블 · 시퀀스 · 뷰 · 인덱스 생성 (Data Modeler에서 생성) |
| `02_test_data.sql` | 테스트 데이터 |

- DDL은 Data Modeler 설계 파일에서 다시 생성해서 덮어씁니다. 직접 손으로 고치지 않습니다.
- 테스트 데이터를 바꾸면 PR에 어떤 데이터를 넣었는지 적어 주세요.
