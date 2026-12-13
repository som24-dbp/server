package model.dao;

import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

import model.dto.TeamDetail.Member;
import model.dto.TeamDetail.Task;
import model.dto.TeamDetail.TaskInput;

public class TeamTaskDAO {
    private static final String SEOUL_NOW =
            "CAST(SYSTIMESTAMP AT TIME ZONE 'Asia/Seoul' AS DATE)";

    // 팀 작업과 요청 회원의 미결산 오늘 계획 포함 여부 조회
    private static final String TASK_SQL = """
            SELECT v.TODO_ID, v.TITLE, v.DESCRIPTION, v.IMPORTANCE, v.STATUS,
                   TO_CHAR(v.DUE_DATE, 'YYYY-MM-DD') AS DUE_DATE_TEXT,
                   v.USER_ID AS OWNER_ID, u.NICKNAME AS OWNER_NICKNAME,
                   TO_CHAR(v.CREATED_AT, 'YYYY-MM-DD"T"HH24:MI:SS') AS CREATED_AT_TEXT,
                   TO_CHAR(v.COMPLETED_AT, 'YYYY-MM-DD"T"HH24:MI:SS') AS COMPLETED_AT_TEXT,
                   v.PRIORITY_SCORE,
                   CASE WHEN EXISTS (
                       SELECT 1 FROM PLAN_ITEM pi
                       JOIN DAILY_PLAN p ON p.PLAN_ID = pi.PLAN_ID
                       WHERE pi.TODO_ID = v.TODO_ID AND p.USER_ID = ?
                         AND pi.RESULT <> 'HANDED_OVER'
                         AND p.PLAN_DATE =
                             TRUNC(CAST(SYSTIMESTAMP AT TIME ZONE 'Asia/Seoul' AS DATE) - 4/24)
                         AND NOT EXISTS (
                             SELECT 1 FROM DAILY_REPORT r WHERE r.PLAN_ID = p.PLAN_ID
                         )
                   ) THEN 1 ELSE 0 END AS IN_TODAY_PLAN
            FROM V_TODO_PRIORITY v
            JOIN USER_INFO u ON u.USER_ID = v.USER_ID
            WHERE v.TEAM_ID = ?
            """;

    public List<Member> findMembers(Connection conn, long teamId) throws SQLException {
        String sql = """
                SELECT m.USER_ID, u.NICKNAME, u.CHARACTER_TYPE,
                       TO_CHAR(m.JOINED_AT, 'YYYY-MM-DD"T"HH24:MI:SS') AS JOINED_AT_TEXT
                FROM TEAM_MEMBER m
                JOIN USER_INFO u ON u.USER_ID = m.USER_ID
                WHERE m.TEAM_ID = ?
                ORDER BY m.JOINED_AT, m.USER_ID
                """;

        List<Member> members = new ArrayList<>();

        try (PreparedStatement statement = conn.prepareStatement(sql)) {
            statement.setLong(1, teamId);

            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    members.add(new Member(
                            rows.getLong("USER_ID"),
                            rows.getString("NICKNAME"),
                            rows.getString("CHARACTER_TYPE"),
                            rows.getString("JOINED_AT_TEXT")
                    ));
                }
            }
        }

        return members;
    }

    public List<Task> findTasks(Connection conn, long viewerId, long teamId)
            throws SQLException {
        String sql = TASK_SQL + "ORDER BY v.DUE_DATE NULLS LAST, v.TODO_ID";
        List<Task> tasks = new ArrayList<>();

        try (PreparedStatement statement = conn.prepareStatement(sql)) {
            statement.setLong(1, viewerId);
            statement.setLong(2, teamId);

            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    tasks.add(readTask(rows));
                }
            }
        }

        return tasks;
    }

    public Task findTask(Connection conn, long viewerId, long teamId, long todoId)
            throws SQLException {
        String sql = TASK_SQL + "AND v.TODO_ID = ?";

        try (PreparedStatement statement = conn.prepareStatement(sql)) {
            statement.setLong(1, viewerId);
            statement.setLong(2, teamId);
            statement.setLong(3, todoId);

            try (ResultSet rows = statement.executeQuery()) {
                return rows.next() ? readTask(rows) : null;
            }
        }
    }

    public boolean teamExists(Connection conn, long teamId) throws SQLException {
        String sql = "SELECT 1 FROM TEAM WHERE TEAM_ID = ?";

        try (PreparedStatement statement = conn.prepareStatement(sql)) {
            statement.setLong(1, teamId);

            try (ResultSet rows = statement.executeQuery()) {
                return rows.next();
            }
        }
    }

    public boolean lockMember(Connection conn, long teamId, long userId)
            throws SQLException {
        String sql = "SELECT USER_ID FROM TEAM_MEMBER "
                   + "WHERE TEAM_ID = ? AND USER_ID = ? FOR UPDATE";

        try (PreparedStatement statement = conn.prepareStatement(sql)) {
            statement.setLong(1, teamId);
            statement.setLong(2, userId);

            try (ResultSet rows = statement.executeQuery()) {
                return rows.next();
            }
        }
    }

    public Long lockTaskOwner(Connection conn, long teamId, long todoId)
            throws SQLException {
        // 담당자 확인과 작업 변경 사이의 동시 수정 방지
        String sql = "SELECT USER_ID FROM TODO "
                   + "WHERE TEAM_ID = ? AND TODO_ID = ? FOR UPDATE";

        try (PreparedStatement statement = conn.prepareStatement(sql)) {
            statement.setLong(1, teamId);
            statement.setLong(2, todoId);

            try (ResultSet rows = statement.executeQuery()) {
                return rows.next() ? rows.getLong("USER_ID") : null;
            }
        }
    }

    public long insert(Connection conn, long teamId, TaskInput input) throws SQLException {
        long id;

        // 개인 투두와 공통으로 사용하는 작업 ID 시퀀스
        try (PreparedStatement statement =
                     conn.prepareStatement("SELECT SEQ_TODO.NEXTVAL FROM DUAL");
             ResultSet rows = statement.executeQuery()) {
            if (!rows.next()) {
                throw new SQLException("작업 ID를 발급받지 못했습니다.");
            }
            id = rows.getLong(1);
        }

        String sql = """
                INSERT INTO TODO
                    (TODO_ID, TEAM_ID, TITLE, DESCRIPTION, IMPORTANCE, DUE_DATE, USER_ID,
                     CATEGORY_ID, STATUS, CREATED_AT)
                VALUES (?, ?, ?, ?, ?, ?, ?, NULL, 'PLANNED',
                """ + SEOUL_NOW + ")";

        try (PreparedStatement statement = conn.prepareStatement(sql)) {
            statement.setLong(1, id);
            statement.setLong(2, teamId);
            bindInput(statement, 3, input);
            requireOneRow(statement.executeUpdate());
        }

        return id;
    }

    public void update(Connection conn, long teamId, long todoId, TaskInput input)
            throws SQLException {
        // 편집 요청에서 상태와 완료 시각의 보존
        String sql = """
                UPDATE TODO
                SET TITLE = ?, DESCRIPTION = ?, IMPORTANCE = ?, DUE_DATE = ?, USER_ID = ?
                WHERE TEAM_ID = ? AND TODO_ID = ?
                """;

        try (PreparedStatement statement = conn.prepareStatement(sql)) {
            bindInput(statement, 1, input);
            statement.setLong(6, teamId);
            statement.setLong(7, todoId);
            requireOneRow(statement.executeUpdate());
        }
    }

    public void changeStatus(Connection conn, long teamId, long todoId, String status)
            throws SQLException {
        // 완료 재요청의 기존 시각 유지와 완료 취소의 시각 초기화
        String sql = "UPDATE TODO SET STATUS = ?, COMPLETED_AT = "
                + "CASE WHEN ? = 'COMPLETED' THEN COALESCE(COMPLETED_AT, " + SEOUL_NOW
                + ") ELSE NULL END WHERE TEAM_ID = ? AND TODO_ID = ?";

        try (PreparedStatement statement = conn.prepareStatement(sql)) {
            statement.setString(1, status);
            statement.setString(2, status);
            statement.setLong(3, teamId);
            statement.setLong(4, todoId);
            requireOneRow(statement.executeUpdate());
        }
    }

    public void handOverPlanItems(Connection conn, long todoId, long oldOwnerId)
            throws SQLException {
        // 담당자가 바뀐 작업은 이전 담당자의 결산 전 계획에서 인계 항목으로 처리
        String sql = """
                UPDATE PLAN_ITEM pi
                SET RESULT = 'HANDED_OVER'
                WHERE pi.TODO_ID = ? AND pi.RESULT = 'PENDING'
                  AND pi.PLAN_ID IN (
                      SELECT p.PLAN_ID FROM DAILY_PLAN p
                      WHERE p.USER_ID = ?
                        AND NOT EXISTS (SELECT 1 FROM DAILY_REPORT r WHERE r.PLAN_ID = p.PLAN_ID)
                  )
                """;

        try (PreparedStatement statement = conn.prepareStatement(sql)) {
            statement.setLong(1, todoId);
            statement.setLong(2, oldOwnerId);
            statement.executeUpdate();
        }
    }

    public void closePendingPasses(Connection conn, long todoId) throws SQLException {
        String sql = "UPDATE TASK_PASS SET PASS_STATUS = 'CLOSED', RESPONDED_AT = "
                + SEOUL_NOW + " WHERE TODO_ID = ? AND PASS_STATUS = 'PENDING'";

        try (PreparedStatement statement = conn.prepareStatement(sql)) {
            statement.setLong(1, todoId);
            statement.executeUpdate();
        }
    }

    public void delete(Connection conn, long teamId, long todoId) throws SQLException {
        // 미결산 계획 항목 삭제와 결산 스냅샷 보존
        String planSql = """
                DELETE FROM PLAN_ITEM
                WHERE TODO_ID = ?
                  AND NOT EXISTS (
                      SELECT 1 FROM DAILY_REPORT r WHERE r.PLAN_ID = PLAN_ITEM.PLAN_ID
                  )
                """;

        try (PreparedStatement statement = conn.prepareStatement(planSql)) {
            statement.setLong(1, todoId);
            statement.executeUpdate();
        }

        // 결산 항목의 TODO_ID는 SET NULL, 연결된 패스는 CASCADE 처리
        String todoSql = "DELETE FROM TODO WHERE TEAM_ID = ? AND TODO_ID = ?";

        try (PreparedStatement statement = conn.prepareStatement(todoSql)) {
            statement.setLong(1, teamId);
            statement.setLong(2, todoId);
            requireOneRow(statement.executeUpdate());
        }
    }

    private void bindInput(PreparedStatement statement, int first, TaskInput input)
            throws SQLException {
        statement.setString(first, input.title());
        statement.setString(first + 1, input.description());
        statement.setInt(first + 2, input.importance());
        statement.setDate(
                first + 3,
                input.dueDate() == null ? null : Date.valueOf(input.dueDate())
        );
        statement.setLong(first + 4, input.assigneeId());
    }

    private void requireOneRow(int affected) throws SQLException {
        if (affected != 1) {
            throw new SQLException("작업 한 건을 변경하지 못했습니다.");
        }
    }

    private Task readTask(ResultSet rows) throws SQLException {
        return new Task(
                rows.getLong("TODO_ID"),
                rows.getString("TITLE"),
                rows.getString("DESCRIPTION"),
                rows.getInt("IMPORTANCE"),
                rows.getString("DUE_DATE_TEXT"),
                rows.getString("STATUS"),
                rows.getLong("OWNER_ID"),
                rows.getString("OWNER_NICKNAME"),
                rows.getString("CREATED_AT_TEXT"),
                rows.getString("COMPLETED_AT_TEXT"),
                rows.getInt("PRIORITY_SCORE"),
                rows.getInt("IN_TODAY_PLAN") == 1
        );
    }
}