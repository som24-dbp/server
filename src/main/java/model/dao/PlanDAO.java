package model.dao;

import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import model.domain.DailyPlan;
import model.domain.PlanItem;
import model.dto.PlanCandidate;

public class PlanDAO {
    private static final String SEOUL_NOW =
            "CAST(SYSTIMESTAMP AT TIME ZONE 'Asia/Seoul' AS DATE)";

    // 계획 잠금 결과
    public record PlanRow(long id, boolean rest, boolean confirmed, boolean settled) {
    }

    public LocalDate today(Connection conn) throws SQLException {
        // 한국 시간 기준, 하루 경계 오전 4시
        String sql = "SELECT TRUNC(" + SEOUL_NOW + " - 4/24) FROM DUAL";

        try (PreparedStatement statement = conn.prepareStatement(sql);
             ResultSet rows = statement.executeQuery()) {
            rows.next();
            return rows.getDate(1).toLocalDate();
        }
    }

    public DailyPlan findByDate(Connection conn, long userId, LocalDate date) throws SQLException {
        String sql = """
                SELECT p.PLAN_ID, p.IS_REST,
                       TO_CHAR(p.CONFIRMED_AT, 'YYYY-MM-DD"T"HH24:MI:SS') AS CONFIRMED_AT_TEXT,
                       CASE WHEN EXISTS (
                           SELECT 1 FROM DAILY_REPORT r WHERE r.PLAN_ID = p.PLAN_ID
                       ) THEN 1 ELSE 0 END AS SETTLED
                FROM DAILY_PLAN p
                WHERE p.USER_ID = ? AND p.PLAN_DATE = ?
                """;
        long planId;
        boolean rest;
        String confirmedAt;
        boolean settled;

        try (PreparedStatement statement = conn.prepareStatement(sql)) {
            statement.setLong(1, userId);
            statement.setDate(2, Date.valueOf(date));

            try (ResultSet rows = statement.executeQuery()) {
                if (!rows.next()) {
                    return new DailyPlan(null, date.toString(), false, false, null, false,
                            List.of());
                }
                planId = rows.getLong("PLAN_ID");
                rest = "Y".equals(rows.getString("IS_REST"));
                confirmedAt = rows.getString("CONFIRMED_AT_TEXT");
                settled = rows.getInt("SETTLED") == 1;
            }
        }

        return new DailyPlan(planId, date.toString(), rest, confirmedAt != null, confirmedAt,
                settled, findItems(conn, planId));
    }

    public List<PlanCandidate> findPlanCandidates(Connection conn, long userId, LocalDate today)
            throws SQLException {
        // 미완료 담당 작업을 우선순위 점수순으로, 어제 성적표에서 이월한 작업 표시
        String sql = """
                SELECT v.TODO_ID, v.TITLE, v.IMPORTANCE, TO_CHAR(v.DUE_DATE, 'YYYY-MM-DD') AS DUE,
                       v.STATUS, v.PRIORITY_SCORE, v.CATEGORY_ID, c.CATEGORY_NAME,
                       v.TEAM_ID, tm.TEAM_NAME,
                       CASE WHEN EXISTS (
                           SELECT 1 FROM PLAN_ITEM pi JOIN DAILY_PLAN p ON p.PLAN_ID = pi.PLAN_ID
                           WHERE pi.TODO_ID = v.TODO_ID AND p.USER_ID = ? AND p.PLAN_DATE = ?
                       ) THEN 1 ELSE 0 END AS IN_PLAN,
                       CASE WHEN EXISTS (
                           SELECT 1 FROM PLAN_ITEM pi JOIN DAILY_PLAN p ON p.PLAN_ID = pi.PLAN_ID
                           WHERE pi.TODO_ID = v.TODO_ID AND p.USER_ID = ?
                             AND p.PLAN_DATE = ? - 1 AND pi.IS_CARRIED = 'Y'
                       ) THEN 1 ELSE 0 END AS CARRIED
                FROM V_TODO_PRIORITY v
                LEFT JOIN CATEGORY c ON c.CATEGORY_ID = v.CATEGORY_ID
                LEFT JOIN TEAM tm ON tm.TEAM_ID = v.TEAM_ID
                WHERE v.USER_ID = ? AND v.STATUS <> 'COMPLETED'
                ORDER BY CARRIED DESC, v.PRIORITY_SCORE DESC, v.DUE_DATE NULLS LAST, v.TODO_ID
                """;
        List<PlanCandidate> candidates = new ArrayList<>();

        try (PreparedStatement statement = conn.prepareStatement(sql)) {
            statement.setLong(1, userId);
            statement.setDate(2, Date.valueOf(today));
            statement.setLong(3, userId);
            statement.setDate(4, Date.valueOf(today));
            statement.setLong(5, userId);

            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    candidates.add(new PlanCandidate(
                            rows.getLong("TODO_ID"), rows.getString("TITLE"),
                            rows.getInt("IMPORTANCE"), rows.getString("DUE"),
                            rows.getString("STATUS"), rows.getInt("PRIORITY_SCORE"),
                            nullableLong(rows, "CATEGORY_ID"), rows.getString("CATEGORY_NAME"),
                            nullableLong(rows, "TEAM_ID"), rows.getString("TEAM_NAME"),
                            rows.getInt("IN_PLAN") == 1, rows.getInt("CARRIED") == 1));
                }
            }
        }

        return candidates;
    }

    public PlanRow lockOrCreate(Connection conn, long userId, LocalDate date) throws SQLException {
        PlanRow plan = lock(conn, userId, date);
        if (plan != null) {
            return plan;
        }

        long id = nextId(conn, "SEQ_PLAN");
        String sql = "INSERT INTO DAILY_PLAN (PLAN_ID, USER_ID, PLAN_DATE, IS_REST, CONFIRMED_AT) "
                   + "VALUES (?, ?, ?, 'N', NULL)";

        try (PreparedStatement statement = conn.prepareStatement(sql)) {
            statement.setLong(1, id);
            statement.setLong(2, userId);
            statement.setDate(3, Date.valueOf(date));
            requireOneRow(statement.executeUpdate());
        }

        return new PlanRow(id, false, false, false);
    }

    public PlanRow lock(Connection conn, long userId, LocalDate date) throws SQLException {
        // 같은 날 계획의 동시 확정·휴식일 지정 방지
        String sql = """
                SELECT p.PLAN_ID, p.IS_REST,
                       CASE WHEN p.CONFIRMED_AT IS NULL THEN 0 ELSE 1 END AS CONFIRMED,
                       CASE WHEN EXISTS (
                           SELECT 1 FROM DAILY_REPORT r WHERE r.PLAN_ID = p.PLAN_ID
                       ) THEN 1 ELSE 0 END AS SETTLED
                FROM DAILY_PLAN p
                WHERE p.USER_ID = ? AND p.PLAN_DATE = ?
                FOR UPDATE OF p.PLAN_ID
                """;

        try (PreparedStatement statement = conn.prepareStatement(sql)) {
            statement.setLong(1, userId);
            statement.setDate(2, Date.valueOf(date));

            try (ResultSet rows = statement.executeQuery()) {
                if (!rows.next()) {
                    return null;
                }
                return new PlanRow(rows.getLong("PLAN_ID"), "Y".equals(rows.getString("IS_REST")),
                        rows.getInt("CONFIRMED") == 1, rows.getInt("SETTLED") == 1);
            }
        }
    }

    public int insertItem(Connection conn, long userId, long planId, long todoId,
                          boolean addedLate) throws SQLException {
        // 확정 당시 제목·우선순위 점수·중요 여부(55점 이상) 저장
        String sql = """
                INSERT INTO PLAN_ITEM
                    (ITEM_ID, PLAN_ID, TODO_ID, TITLE_SNAPSHOT, SCORE_SNAPSHOT, IS_IMPORTANT,
                     ADDED_LATE, RESULT, IS_CARRIED)
                SELECT SEQ_PLAN_ITEM.NEXTVAL, ?, v.TODO_ID, v.TITLE, v.PRIORITY_SCORE,
                       CASE WHEN v.PRIORITY_SCORE >= 55 THEN 'Y' ELSE 'N' END,
                       ?, 'PENDING', 'N'
                FROM V_TODO_PRIORITY v
                WHERE v.TODO_ID = ? AND v.USER_ID = ? AND v.STATUS <> 'COMPLETED'
                """;

        try (PreparedStatement statement = conn.prepareStatement(sql)) {
            statement.setLong(1, planId);
            statement.setString(2, addedLate ? "Y" : "N");
            statement.setLong(3, todoId);
            statement.setLong(4, userId);
            return statement.executeUpdate();
        }
    }

    public boolean hasItem(Connection conn, long planId, long todoId) throws SQLException {
        String sql = "SELECT 1 FROM PLAN_ITEM WHERE PLAN_ID = ? AND TODO_ID = ?";

        try (PreparedStatement statement = conn.prepareStatement(sql)) {
            statement.setLong(1, planId);
            statement.setLong(2, todoId);

            try (ResultSet rows = statement.executeQuery()) {
                return rows.next();
            }
        }
    }

    public void confirm(Connection conn, long planId) throws SQLException {
        String sql = "UPDATE DAILY_PLAN SET CONFIRMED_AT = " + SEOUL_NOW
                   + " WHERE PLAN_ID = ? AND CONFIRMED_AT IS NULL AND IS_REST = 'N'";

        try (PreparedStatement statement = conn.prepareStatement(sql)) {
            statement.setLong(1, planId);
            requireOneRow(statement.executeUpdate());
        }
    }

    public int countRestInWeek(Connection conn, long userId, LocalDate date) throws SQLException {
        // 같은 주(월~일)의 다른 날 휴식일 수
        String sql = """
                SELECT COUNT(*) FROM DAILY_PLAN
                WHERE USER_ID = ? AND IS_REST = 'Y'
                  AND PLAN_DATE >= TRUNC(?, 'IW') AND PLAN_DATE < TRUNC(?, 'IW') + 7
                  AND PLAN_DATE <> ?
                """;

        try (PreparedStatement statement = conn.prepareStatement(sql)) {
            statement.setLong(1, userId);
            statement.setDate(2, Date.valueOf(date));
            statement.setDate(3, Date.valueOf(date));
            statement.setDate(4, Date.valueOf(date));

            try (ResultSet rows = statement.executeQuery()) {
                rows.next();
                return rows.getInt(1);
            }
        }
    }

    public void markRest(Connection conn, long planId, boolean rest) throws SQLException {
        String sql = "UPDATE DAILY_PLAN SET IS_REST = ? WHERE PLAN_ID = ? AND CONFIRMED_AT IS NULL";

        try (PreparedStatement statement = conn.prepareStatement(sql)) {
            statement.setString(1, rest ? "Y" : "N");
            statement.setLong(2, planId);
            requireOneRow(statement.executeUpdate());
        }
    }

    private List<PlanItem> findItems(Connection conn, long planId) throws SQLException {
        String sql = """
                SELECT pi.ITEM_ID, pi.TODO_ID, t.TEAM_ID, pi.TITLE_SNAPSHOT, pi.SCORE_SNAPSHOT,
                       pi.IS_IMPORTANT, pi.ADDED_LATE, pi.RESULT, pi.IS_CARRIED, t.STATUS
                FROM PLAN_ITEM pi
                LEFT JOIN TODO t ON t.TODO_ID = pi.TODO_ID
                WHERE pi.PLAN_ID = ?
                ORDER BY pi.ADDED_LATE, pi.SCORE_SNAPSHOT DESC NULLS LAST, pi.ITEM_ID
                """;
        List<PlanItem> items = new ArrayList<>();

        try (PreparedStatement statement = conn.prepareStatement(sql)) {
            statement.setLong(1, planId);

            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    int score = rows.getInt("SCORE_SNAPSHOT");
                    Integer snapshot = rows.wasNull() ? null : score;

                    items.add(new PlanItem(
                            rows.getLong("ITEM_ID"), nullableLong(rows, "TODO_ID"),
                            nullableLong(rows, "TEAM_ID"), rows.getString("TITLE_SNAPSHOT"),
                            snapshot, "Y".equals(rows.getString("IS_IMPORTANT")),
                            "Y".equals(rows.getString("ADDED_LATE")), rows.getString("RESULT"),
                            "Y".equals(rows.getString("IS_CARRIED")), rows.getString("STATUS")));
                }
            }
        }

        return items;
    }

    private Long nullableLong(ResultSet rows, String column) throws SQLException {
        long value = rows.getLong(column);
        return rows.wasNull() ? null : value;
    }

    private long nextId(Connection conn, String sequence) throws SQLException {
        try (PreparedStatement statement =
                     conn.prepareStatement("SELECT " + sequence + ".NEXTVAL FROM DUAL");
             ResultSet rows = statement.executeQuery()) {
            if (!rows.next()) {
                throw new SQLException(sequence + " 번호를 발급받지 못했습니다.");
            }
            return rows.getLong(1);
        }
    }

    private void requireOneRow(int count) throws SQLException {
        if (count != 1) {
            throw new SQLException("변경된 행 수가 1이 아닙니다: " + count);
        }
    }
}
