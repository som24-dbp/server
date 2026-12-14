-- SomToDo v3 synthetic demonstration data
SET SERVEROUTPUT ON

DECLARE
    c_leader_email CONSTANT VARCHAR2(255) := 'somtodo-demo-leader@example.test';
    c_member_email CONSTANT VARCHAR2(255) := 'somtodo-demo-member@example.test';
    v_now DATE := CAST(SYSTIMESTAMP AT TIME ZONE 'Asia/Seoul' AS DATE);
    v_today DATE := TRUNC(v_now - 4/24);
    v_yesterday DATE := v_today - 1;
    v_leader_id USER_INFO.USER_ID%TYPE;
    v_member_id USER_INFO.USER_ID%TYPE;
    v_category_id CATEGORY.CATEGORY_ID%TYPE;
    v_team_id TEAM.TEAM_ID%TYPE;
    v_plan_id DAILY_PLAN.PLAN_ID%TYPE;
    v_done_id TODO.TODO_ID%TYPE;
    v_carry_id TODO.TODO_ID%TYPE;
    v_team_todo_id TODO.TODO_ID%TYPE;
    v_invite_code TEAM.INVITE_CODE%TYPE := SUBSTR(RAWTOHEX(SYS_GUID()), -10);
    v_existing PLS_INTEGER;
BEGIN
    SAVEPOINT somtodo_demo_seed;

    SELECT COUNT(*) INTO v_existing
    FROM USER_INFO WHERE EMAIL IN (c_leader_email, c_member_email);

    IF v_existing = 2 THEN
        DBMS_OUTPUT.PUT_LINE('Demo accounts already exist. No changes made.');
        RETURN;
    ELSIF v_existing = 1 THEN
        RAISE_APPLICATION_ERROR(-20001, 'A demo email already exists. No data was added.');
    END IF;

    INSERT INTO USER_INFO (
        USER_ID, EMAIL, PASSWORD_HASH, NICKNAME, CHARACTER_TYPE,
        CHAR_LEVEL, GROWTH_POINT, STREAK_DAYS, LAST_SETTLED_DATE
    ) VALUES (
        SEQ_USER.NEXTVAL, c_leader_email, '85e5432d6140a91f8de4ae5233fb8173263c3f4f345aab29dc987c8e2f2bb916', '시연 팀장',
        'springSom', 2, 24, 0, v_yesterday
    ) RETURNING USER_ID INTO v_leader_id;

    INSERT INTO USER_INFO (USER_ID, EMAIL, PASSWORD_HASH, NICKNAME, CHARACTER_TYPE)
    VALUES (SEQ_USER.NEXTVAL, c_member_email, '29f8819a49d6fd114721da83fe6d4118c8cee2e17a049cf68a2614310e46f846', '시연 팀원', 'autumnSom')
    RETURNING USER_ID INTO v_member_id;

    INSERT INTO CATEGORY (CATEGORY_ID, CATEGORY_NAME, USER_ID)
    VALUES (SEQ_CATEGORY.NEXTVAL, '데모 수업', v_leader_id)
    RETURNING CATEGORY_ID INTO v_category_id;

    INSERT INTO TEAM (TEAM_ID, TEAM_NAME, INVITE_CODE, LEADER_ID, CREATED_AT)
    VALUES (SEQ_TEAM.NEXTVAL, '솜투두 시연 팀', v_invite_code, v_leader_id, v_now)
    RETURNING TEAM_ID INTO v_team_id;

    INSERT INTO TEAM_MEMBER (TEAM_ID, USER_ID, JOINED_AT)
    VALUES (v_team_id, v_leader_id, v_now);

    INSERT INTO TEAM_MEMBER (TEAM_ID, USER_ID, JOINED_AT)
    VALUES (v_team_id, v_member_id, v_now);

    INSERT INTO TODO (TODO_ID, TITLE, IMPORTANCE, DUE_DATE, STATUS, USER_ID, CATEGORY_ID, CREATED_AT, COMPLETED_AT)
    VALUES (SEQ_TODO.NEXTVAL, '어제 발표 대본 확인', 5, v_yesterday, 'COMPLETED', v_leader_id, v_category_id, v_yesterday + 8/24, v_yesterday + 15/24)
    RETURNING TODO_ID INTO v_done_id;

    INSERT INTO TODO (TODO_ID, TITLE, IMPORTANCE, DUE_DATE, USER_ID, CATEGORY_ID, CREATED_AT)
    VALUES (SEQ_TODO.NEXTVAL, '데이터베이스 노트 정리', 3, v_today + 1, v_leader_id, v_category_id, v_yesterday + 8/24)
    RETURNING TODO_ID INTO v_carry_id;

    INSERT INTO TODO (TODO_ID, TITLE, IMPORTANCE, DUE_DATE, USER_ID, CATEGORY_ID, CREATED_AT)
    VALUES (SEQ_TODO.NEXTVAL, '오늘 발표 자료 마무리', 5, v_today, v_leader_id, v_category_id, v_now);

    INSERT INTO TODO (TODO_ID, TITLE, IMPORTANCE, DUE_DATE, USER_ID, TEAM_ID, CREATED_AT)
    VALUES (SEQ_TODO.NEXTVAL, '팀 발표 자료 검토', 4, v_today + 1, v_leader_id, v_team_id, v_now)
    RETURNING TODO_ID INTO v_team_todo_id;

    INSERT INTO TODO (TODO_ID, TITLE, IMPORTANCE, DUE_DATE, USER_ID, TEAM_ID, CREATED_AT)
    VALUES (SEQ_TODO.NEXTVAL, '시연 순서 정리', 3, v_today + 2, v_member_id, v_team_id, v_now);

    INSERT INTO DAILY_PLAN (PLAN_ID, USER_ID, PLAN_DATE, CONFIRMED_AT)
    VALUES (SEQ_PLAN.NEXTVAL, v_leader_id, v_yesterday, v_yesterday + 9/24)
    RETURNING PLAN_ID INTO v_plan_id;

    INSERT INTO PLAN_ITEM (ITEM_ID, PLAN_ID, TODO_ID, TITLE_SNAPSHOT, SCORE_SNAPSHOT, IS_IMPORTANT, RESULT)
    VALUES (SEQ_PLAN_ITEM.NEXTVAL, v_plan_id, v_done_id, '어제 발표 대본 확인', 80, 'Y', 'DONE');

    INSERT INTO PLAN_ITEM (ITEM_ID, PLAN_ID, TODO_ID, TITLE_SNAPSHOT, SCORE_SNAPSHOT, IS_IMPORTANT, RESULT)
    VALUES (SEQ_PLAN_ITEM.NEXTVAL, v_plan_id, v_carry_id, '데이터베이스 노트 정리', 45, 'N', 'NOT_DONE');

    INSERT INTO DAILY_REPORT (
        REPORT_ID, PLAN_ID, TARGET_COUNT, DONE_COUNT, IMPORTANT_COUNT,
        IMPORTANT_DONE, HANDOVER_COUNT, POINT_CHANGE, POINT_AFTER,
        STREAK_AFTER, LEVEL_BEFORE, LEVEL_AFTER, SETTLE_TYPE, SETTLED_AT
    ) VALUES (
        SEQ_REPORT.NEXTVAL, v_plan_id, 2, 1, 1, 1, 0, 4, 24, 0, 2, 2, 'MANUAL', v_yesterday + 19/24
    );

    INSERT INTO TASK_PASS (PASS_ID, TODO_ID, FROM_USER_ID, TO_USER_ID, PASS_MESSAGE, REQUESTED_AT)
    VALUES (SEQ_PASS.NEXTVAL, v_team_todo_id, v_leader_id, v_member_id, '발표 자료의 마지막 두 장을 검토해 줄 수 있을까요?', v_now);

    COMMIT;
    DBMS_OUTPUT.PUT_LINE('Demo accounts: ' || c_leader_email || ', ' || c_member_email);
    DBMS_OUTPUT.PUT_LINE('Demo team invite code: ' || v_invite_code);
EXCEPTION
    WHEN OTHERS THEN
        ROLLBACK TO somtodo_demo_seed;
        RAISE;
END;
/
