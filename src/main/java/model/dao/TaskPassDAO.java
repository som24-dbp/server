package model.dao;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

import model.domain.TaskPass;

public class TaskPassDAO {
    private static final String SEOUL_NOW =
            "CAST(SYSTIMESTAMP AT TIME ZONE 'Asia/Seoul' AS DATE)";

    private static final String PASS_SQL = """
            SELECT tp.PASS_ID, tp.TODO_ID, t.TITLE, t.STATUS AS TODO_STATUS,
                   t.TEAM_ID, tm.TEAM_NAME,
                   tp.FROM_USER_ID, fu.NICKNAME AS FROM_NICKNAME,
                   tp.TO_USER_ID, tu.NICKNAME AS TO_NICKNAME,
                   tp.PASS_MESSAGE, tp.PASS_STATUS,
                   TO_CHAR(tp.REQUESTED_AT, 'YYYY-MM-DD"T"HH24:MI:SS') AS REQUESTED_AT_TEXT,
                   TO_CHAR(tp.RESPONDED_AT, 'YYYY-MM-DD"T"HH24:MI:SS') AS RESPONDED_AT_TEXT
            FROM TASK_PASS tp
            JOIN TODO t ON t.TODO_ID = tp.TODO_ID
            LEFT JOIN TEAM tm ON tm.TEAM_ID = t.TEAM_ID
            JOIN USER_INFO fu ON fu.USER_ID = tp.FROM_USER_ID
            JOIN USER_INFO tu ON tu.USER_ID = tp.TO_USER_ID
            """;

    // 패스할 작업의 현재 상태
    public record TodoState(long ownerId, Long teamId, String status) {
    }

    // 응답 전 잠근 패스 요청
    public record PassRow(long todoId, long fromUserId, long toUserId, String status) {
    }

    public TodoState findTodo(Connection conn, long todoId) throws SQLException {
        return readTodo(conn, todoId, "");
    }

    public TodoState lockTodo(Connection conn, long todoId) throws SQLException {
        return readTodo(conn, todoId, " FOR UPDATE");
    }

    private TodoState readTodo(Connection conn, long todoId, String lock) throws SQLException {
        String sql = "SELECT USER_ID, TEAM_ID, STATUS FROM TODO WHERE TODO_ID = ?" + lock;

        try (PreparedStatement statement = conn.prepareStatement(sql)) {
            statement.setLong(1, todoId);

            try (ResultSet rows = statement.executeQuery()) {
                if (!rows.next()) {
                    return null;
                }
                long teamId = rows.getLong("TEAM_ID");
                Long team = rows.wasNull() ? null : teamId;
                return new TodoState(rows.getLong("USER_ID"), team, rows.getString("STATUS"));
            }
        }
    }

    public boolean isTeamMember(Connection conn, long teamId, long userId) throws SQLException {
        String sql = "SELECT 1 FROM TEAM_MEMBER WHERE TEAM_ID = ? AND USER_ID = ?";

        try (PreparedStatement statement = conn.prepareStatement(sql)) {
            statement.setLong(1, teamId);
            statement.setLong(2, userId);

            try (ResultSet rows = statement.executeQuery()) {
                return rows.next();
            }
        }
    }

    public boolean existsPending(Connection conn, long todoId) throws SQLException {
        String sql = "SELECT 1 FROM TASK_PASS WHERE TODO_ID = ? AND PASS_STATUS = 'PENDING'";

        try (PreparedStatement statement = conn.prepareStatement(sql)) {
            statement.setLong(1, todoId);

            try (ResultSet rows = statement.executeQuery()) {
                return rows.next();
            }
        }
    }

    public long create(Connection conn, long todoId, long fromUserId, long toUserId,
                       String message) throws SQLException {
        long id;

        try (PreparedStatement statement =
                     conn.prepareStatement("SELECT SEQ_PASS.NEXTVAL FROM DUAL");
             ResultSet rows = statement.executeQuery()) {
            if (!rows.next()) {
                throw new SQLException("패스 ID를 발급받지 못했습니다.");
            }
            id = rows.getLong(1);
        }

        String sql = """
                INSERT INTO TASK_PASS
                    (PASS_ID, TODO_ID, FROM_USER_ID, TO_USER_ID, PASS_MESSAGE, PASS_STATUS,
                     REQUESTED_AT, RESPONDED_AT)
                VALUES (?, ?, ?, ?, ?, 'PENDING',
                """ + SEOUL_NOW + ", NULL)";

        try (PreparedStatement statement = conn.prepareStatement(sql)) {
            statement.setLong(1, id);
            statement.setLong(2, todoId);
            statement.setLong(3, fromUserId);
            statement.setLong(4, toUserId);
            statement.setString(5, message);
            requireOneRow(statement.executeUpdate());
        }

        return id;
    }

    public List<TaskPass> findList(Connection conn, long userId, boolean received)
            throws SQLException {
        String sql = PASS_SQL + (received ? "WHERE tp.TO_USER_ID = ? " : "WHERE tp.FROM_USER_ID = ? ")
                + "ORDER BY CASE WHEN tp.PASS_STATUS = 'PENDING' THEN 0 ELSE 1 END, "
                + "tp.REQUESTED_AT DESC, tp.PASS_ID DESC";
        List<TaskPass> passes = new ArrayList<>();

        try (PreparedStatement statement = conn.prepareStatement(sql)) {
            statement.setLong(1, userId);

            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    passes.add(readPass(rows));
                }
            }
        }

        return passes;
    }

    public TaskPass findById(Connection conn, long passId) throws SQLException {
        try (PreparedStatement statement = conn.prepareStatement(PASS_SQL + "WHERE tp.PASS_ID = ?")) {
            statement.setLong(1, passId);

            try (ResultSet rows = statement.executeQuery()) {
                return rows.next() ? readPass(rows) : null;
            }
        }
    }

    public PassRow find(Connection conn, long passId) throws SQLException {
        return readPassRow(conn, passId, "");
    }

    public PassRow lock(Connection conn, long passId) throws SQLException {
        return readPassRow(conn, passId, " FOR UPDATE");
    }

    private PassRow readPassRow(Connection conn, long passId, String lock) throws SQLException {
        String sql = "SELECT TODO_ID, FROM_USER_ID, TO_USER_ID, PASS_STATUS FROM TASK_PASS "
                   + "WHERE PASS_ID = ?" + lock;

        try (PreparedStatement statement = conn.prepareStatement(sql)) {
            statement.setLong(1, passId);

            try (ResultSet rows = statement.executeQuery()) {
                if (!rows.next()) {
                    return null;
                }
                return new PassRow(rows.getLong("TODO_ID"), rows.getLong("FROM_USER_ID"),
                        rows.getLong("TO_USER_ID"), rows.getString("PASS_STATUS"));
            }
        }
    }

    public int respond(Connection conn, long passId, String status) throws SQLException {
        // 대기 중인 요청만 응답 (반영 0행이면 다른 요청이 먼저 처리한 것)
        String sql = "UPDATE TASK_PASS SET PASS_STATUS = ?, RESPONDED_AT = " + SEOUL_NOW
                   + " WHERE PASS_ID = ? AND PASS_STATUS = 'PENDING'";

        try (PreparedStatement statement = conn.prepareStatement(sql)) {
            statement.setString(1, status);
            statement.setLong(2, passId);
            return statement.executeUpdate();
        }
    }

    public void changeOwner(Connection conn, long todoId, long fromUserId, long toUserId)
            throws SQLException {
        String sql = "UPDATE TODO SET USER_ID = ? WHERE TODO_ID = ? AND USER_ID = ?";

        try (PreparedStatement statement = conn.prepareStatement(sql)) {
            statement.setLong(1, toUserId);
            statement.setLong(2, todoId);
            statement.setLong(3, fromUserId);
            requireOneRow(statement.executeUpdate());
        }
    }

    public void handOverPlanItems(Connection conn, long todoId, long fromUserId)
            throws SQLException {
        // 요청자의 결산 전 계획 항목은 인계 처리 (평가 대상 제외)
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
            statement.setLong(2, fromUserId);
            statement.executeUpdate();
        }
    }

    private TaskPass readPass(ResultSet rows) throws SQLException {
        long teamId = rows.getLong("TEAM_ID");
        Long team = rows.wasNull() ? null : teamId;

        return new TaskPass(
                rows.getLong("PASS_ID"), rows.getLong("TODO_ID"), rows.getString("TITLE"),
                rows.getString("TODO_STATUS"), team, rows.getString("TEAM_NAME"),
                rows.getLong("FROM_USER_ID"), rows.getString("FROM_NICKNAME"),
                rows.getLong("TO_USER_ID"), rows.getString("TO_NICKNAME"),
                rows.getString("PASS_MESSAGE"), rows.getString("PASS_STATUS"),
                rows.getString("REQUESTED_AT_TEXT"), rows.getString("RESPONDED_AT_TEXT"));
    }

    private void requireOneRow(int count) throws SQLException {
        if (count != 1) {
            throw new SQLException("변경된 행 수가 1이 아닙니다: " + count);
        }
    }
}
