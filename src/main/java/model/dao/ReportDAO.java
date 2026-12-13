package model.dao;

import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import model.domain.DailyReport;
import model.domain.DailyReport.Item;
import model.service.GrowthRule.Growth;
import model.service.GrowthRule.Outcome;

public class ReportDAO {
    private static final String SEOUL_NOW =
            "CAST(SYSTIMESTAMP AT TIME ZONE 'Asia/Seoul' AS DATE)";

    // 결산 기준 시각: 다음 날 오전 4시, 하루 마치기를 누르면 그 시각
    private static final String CUTOFF = "LEAST(" + SEOUL_NOW + ", p.PLAN_DATE + 1 + 4/24)";

    private static final String REPORT_SQL = """
            SELECT r.REPORT_ID, p.PLAN_ID, TO_CHAR(p.PLAN_DATE, 'YYYY-MM-DD') AS PLAN_DATE_TEXT,
                   p.IS_REST, CASE WHEN p.CONFIRMED_AT IS NULL THEN 0 ELSE 1 END AS CONFIRMED,
                   r.TARGET_COUNT, r.DONE_COUNT, r.IMPORTANT_COUNT, r.IMPORTANT_DONE,
                   r.HANDOVER_COUNT, r.POINT_CHANGE, r.POINT_AFTER, r.STREAK_AFTER,
                   r.LEVEL_BEFORE, r.LEVEL_AFTER, r.SETTLE_TYPE,
                   TO_CHAR(r.SETTLED_AT, 'YYYY-MM-DD"T"HH24:MI:SS') AS SETTLED_AT_TEXT
            FROM DAILY_REPORT r
            JOIN DAILY_PLAN p ON p.PLAN_ID = r.PLAN_ID
            """;

    // 결산 계획 정보
    public record PlanState(long planId, boolean rest, boolean confirmed) {
    }

    // 계획 항목 결과 집계
    public record Counts(int target, int done, int important, int importantDone, int handover) {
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

    public LocalDate findPendingStart(Connection conn, long userId) throws SQLException {
        // 마지막 결산 다음 날부터, 결산 기록이 없으면 결산 안 된 첫 계획 날짜부터
        String sql = """
                SELECT NVL(u.LAST_SETTLED_DATE + 1, (
                           SELECT MIN(p.PLAN_DATE) FROM DAILY_PLAN p
                           WHERE p.USER_ID = u.USER_ID
                             AND NOT EXISTS (
                                 SELECT 1 FROM DAILY_REPORT r WHERE r.PLAN_ID = p.PLAN_ID)
                       )) AS START_DATE
                FROM USER_INFO u
                WHERE u.USER_ID = ?
                """;

        try (PreparedStatement statement = conn.prepareStatement(sql)) {
            statement.setLong(1, userId);

            try (ResultSet rows = statement.executeQuery()) {
                if (!rows.next()) {
                    return null;
                }
                Date start = rows.getDate("START_DATE");
                return start == null ? null : start.toLocalDate();
            }
        }
    }

    public Growth lockGrowth(Connection conn, long userId) throws SQLException {
        // 같은 회원의 결산이 동시에 실행되지 않도록 회원 행 잠금
        String sql = "SELECT CHAR_LEVEL, GROWTH_POINT, STREAK_DAYS FROM USER_INFO "
                   + "WHERE USER_ID = ? FOR UPDATE";

        try (PreparedStatement statement = conn.prepareStatement(sql)) {
            statement.setLong(1, userId);

            try (ResultSet rows = statement.executeQuery()) {
                if (!rows.next()) {
                    return null;
                }
                return new Growth(rows.getInt("CHAR_LEVEL"), rows.getInt("GROWTH_POINT"),
                        rows.getInt("STREAK_DAYS"));
            }
        }
    }

    public PlanState findPlan(Connection conn, long userId, LocalDate date) throws SQLException {
        String sql = """
                SELECT PLAN_ID, IS_REST, CASE WHEN CONFIRMED_AT IS NULL THEN 0 ELSE 1 END AS CONFIRMED
                FROM DAILY_PLAN
                WHERE USER_ID = ? AND PLAN_DATE = ?
                FOR UPDATE
                """;

        try (PreparedStatement statement = conn.prepareStatement(sql)) {
            statement.setLong(1, userId);
            statement.setDate(2, Date.valueOf(date));

            try (ResultSet rows = statement.executeQuery()) {
                if (!rows.next()) {
                    return null;
                }
                return new PlanState(rows.getLong("PLAN_ID"),
                        "Y".equals(rows.getString("IS_REST")), rows.getInt("CONFIRMED") == 1);
            }
        }
    }

    public long insertEmptyPlan(Connection conn, long userId, LocalDate date) throws SQLException {
        // 계획을 세우지 않은 날도 성적표를 남기기 위한 미확정 계획
        long id = nextId(conn, "SEQ_PLAN");
        String sql = "INSERT INTO DAILY_PLAN (PLAN_ID, USER_ID, PLAN_DATE, IS_REST, CONFIRMED_AT) "
                   + "VALUES (?, ?, ?, 'N', NULL)";

        try (PreparedStatement statement = conn.prepareStatement(sql)) {
            statement.setLong(1, id);
            statement.setLong(2, userId);
            statement.setDate(3, Date.valueOf(date));
            requireOneRow(statement.executeUpdate());
        }

        return id;
    }

    public void markResults(Connection conn, long planId) throws SQLException {
        // 인계 항목은 그대로 두고, 결산 기준 시각까지 완료했으면 DONE
        String sql = """
                UPDATE PLAN_ITEM pi
                SET RESULT = CASE WHEN EXISTS (
                        SELECT 1 FROM TODO t, DAILY_PLAN p
                        WHERE t.TODO_ID = pi.TODO_ID AND p.PLAN_ID = pi.PLAN_ID
                          AND t.STATUS = 'COMPLETED'
                          AND t.COMPLETED_AT <=""" + " " + CUTOFF + """
                    ) THEN 'DONE' ELSE 'NOT_DONE' END
                WHERE pi.PLAN_ID = ? AND pi.RESULT = 'PENDING'
                """;

        try (PreparedStatement statement = conn.prepareStatement(sql)) {
            statement.setLong(1, planId);
            statement.executeUpdate();
        }
    }

    public Counts countResults(Connection conn, long planId) throws SQLException {
        String sql = """
                SELECT COUNT(CASE WHEN RESULT <> 'HANDED_OVER' THEN 1 END) AS TARGET,
                       COUNT(CASE WHEN RESULT = 'DONE' THEN 1 END) AS DONE,
                       COUNT(CASE WHEN RESULT <> 'HANDED_OVER' AND IS_IMPORTANT = 'Y'
                                  THEN 1 END) AS IMPORTANT,
                       COUNT(CASE WHEN RESULT = 'DONE' AND IS_IMPORTANT = 'Y'
                                  THEN 1 END) AS IMPORTANT_DONE,
                       COUNT(CASE WHEN RESULT = 'HANDED_OVER' THEN 1 END) AS HANDOVER
                FROM PLAN_ITEM
                WHERE PLAN_ID = ?
                """;

        try (PreparedStatement statement = conn.prepareStatement(sql)) {
            statement.setLong(1, planId);

            try (ResultSet rows = statement.executeQuery()) {
                rows.next();
                return new Counts(rows.getInt("TARGET"), rows.getInt("DONE"),
                        rows.getInt("IMPORTANT"), rows.getInt("IMPORTANT_DONE"),
                        rows.getInt("HANDOVER"));
            }
        }
    }

    public boolean hadCandidates(Connection conn, long userId, LocalDate date) throws SQLException {
        // 그날 시작(오전 4시)에 미완료였고 그날 안에 등록된 담당 작업이 있었는지
        String sql = """
                SELECT 1 FROM TODO
                WHERE USER_ID = ?
                  AND CREATED_AT < ? + 1 + 4/24
                  AND (COMPLETED_AT IS NULL OR COMPLETED_AT >= ? + 4/24)
                  AND ROWNUM = 1
                """;

        try (PreparedStatement statement = conn.prepareStatement(sql)) {
            statement.setLong(1, userId);
            statement.setDate(2, Date.valueOf(date));
            statement.setDate(3, Date.valueOf(date));

            try (ResultSet rows = statement.executeQuery()) {
                return rows.next();
            }
        }
    }

    public void insertReport(Connection conn, long planId, Counts counts, Outcome outcome,
                             String settleType) throws SQLException {
        long id = nextId(conn, "SEQ_REPORT");
        String sql = """
                INSERT INTO DAILY_REPORT
                    (REPORT_ID, PLAN_ID, TARGET_COUNT, DONE_COUNT, IMPORTANT_COUNT,
                     IMPORTANT_DONE, HANDOVER_COUNT, POINT_CHANGE, POINT_AFTER, STREAK_AFTER,
                     LEVEL_BEFORE, LEVEL_AFTER, SETTLE_TYPE, SETTLED_AT)
                SELECT ?, p.PLAN_ID, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?,
                """ + CUTOFF + """

                FROM DAILY_PLAN p
                WHERE p.PLAN_ID = ?
                """;

        try (PreparedStatement statement = conn.prepareStatement(sql)) {
            statement.setLong(1, id);
            statement.setInt(2, counts.target());
            statement.setInt(3, counts.done());
            statement.setInt(4, counts.important());
            statement.setInt(5, counts.importantDone());
            statement.setInt(6, counts.handover());
            statement.setInt(7, outcome.pointChange());
            statement.setInt(8, outcome.pointAfter());
            statement.setInt(9, outcome.streakAfter());
            statement.setInt(10, outcome.levelBefore());
            statement.setInt(11, outcome.levelAfter());
            statement.setString(12, settleType);
            statement.setLong(13, planId);
            requireOneRow(statement.executeUpdate());
        }
    }

    public void updateGrowth(Connection conn, long userId, Outcome outcome, LocalDate date)
            throws SQLException {
        String sql = """
                UPDATE USER_INFO
                SET CHAR_LEVEL = ?, GROWTH_POINT = ?, STREAK_DAYS = ?,
                    LAST_SETTLED_DATE = CASE
                        WHEN LAST_SETTLED_DATE IS NULL OR LAST_SETTLED_DATE < ? THEN ?
                        ELSE LAST_SETTLED_DATE END
                WHERE USER_ID = ?
                """;

        try (PreparedStatement statement = conn.prepareStatement(sql)) {
            statement.setInt(1, outcome.levelAfter());
            statement.setInt(2, outcome.pointAfter());
            statement.setInt(3, outcome.streakAfter());
            statement.setDate(4, Date.valueOf(date));
            statement.setDate(5, Date.valueOf(date));
            statement.setLong(6, userId);
            requireOneRow(statement.executeUpdate());
        }
    }

    public DailyReport findByPlan(Connection conn, long planId) throws SQLException {
        try (PreparedStatement statement =
                     conn.prepareStatement(REPORT_SQL + "WHERE p.PLAN_ID = ?")) {
            statement.setLong(1, planId);
            return readOne(conn, statement);
        }
    }

    public DailyReport findByDate(Connection conn, long userId, LocalDate date)
            throws SQLException {
        String sql = REPORT_SQL + "WHERE p.USER_ID = ? AND p.PLAN_DATE = ?";

        try (PreparedStatement statement = conn.prepareStatement(sql)) {
            statement.setLong(1, userId);
            statement.setDate(2, Date.valueOf(date));
            return readOne(conn, statement);
        }
    }

    public List<DailyReport> findList(Connection conn, long userId) throws SQLException {
        // 성장 기록은 항목 없이 최근 날짜부터
        String sql = REPORT_SQL + "WHERE p.USER_ID = ? ORDER BY p.PLAN_DATE DESC";
        List<DailyReport> reports = new ArrayList<>();

        try (PreparedStatement statement = conn.prepareStatement(sql)) {
            statement.setLong(1, userId);

            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    reports.add(readReport(rows));
                }
            }
        }

        return reports;
    }

    public int carry(Connection conn, long userId, long planId, long itemId) throws SQLException {
        // 미완료이고 아직 내 담당인 작업만 다음 날로 이월
        String sql = """
                UPDATE PLAN_ITEM pi
                SET IS_CARRIED = 'Y'
                WHERE pi.ITEM_ID = ? AND pi.PLAN_ID = ? AND pi.RESULT = 'NOT_DONE'
                  AND EXISTS (
                      SELECT 1 FROM TODO t
                      WHERE t.TODO_ID = pi.TODO_ID AND t.USER_ID = ?
                        AND t.STATUS <> 'COMPLETED'
                  )
                """;

        try (PreparedStatement statement = conn.prepareStatement(sql)) {
            statement.setLong(1, itemId);
            statement.setLong(2, planId);
            statement.setLong(3, userId);
            return statement.executeUpdate();
        }
    }

    private DailyReport readOne(Connection conn, PreparedStatement statement)
            throws SQLException {
        DailyReport report;

        try (ResultSet rows = statement.executeQuery()) {
            if (!rows.next()) {
                return null;
            }
            report = readReport(rows);
        }

        return report.withItems(findItems(conn, report.planId()));
    }

    private List<Item> findItems(Connection conn, long planId) throws SQLException {
        String sql = """
                SELECT ITEM_ID, TODO_ID, TITLE_SNAPSHOT, SCORE_SNAPSHOT, IS_IMPORTANT,
                       ADDED_LATE, RESULT, IS_CARRIED
                FROM PLAN_ITEM
                WHERE PLAN_ID = ?
                ORDER BY ADDED_LATE, SCORE_SNAPSHOT DESC NULLS LAST, ITEM_ID
                """;
        List<Item> items = new ArrayList<>();

        try (PreparedStatement statement = conn.prepareStatement(sql)) {
            statement.setLong(1, planId);

            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    long todoId = rows.getLong("TODO_ID");
                    Long todo = rows.wasNull() ? null : todoId;
                    int score = rows.getInt("SCORE_SNAPSHOT");
                    Integer snapshot = rows.wasNull() ? null : score;

                    items.add(new Item(
                            rows.getLong("ITEM_ID"), todo, rows.getString("TITLE_SNAPSHOT"),
                            snapshot, "Y".equals(rows.getString("IS_IMPORTANT")),
                            "Y".equals(rows.getString("ADDED_LATE")), rows.getString("RESULT"),
                            "Y".equals(rows.getString("IS_CARRIED"))));
                }
            }
        }

        return items;
    }

    private DailyReport readReport(ResultSet rows) throws SQLException {
        return new DailyReport(
                rows.getLong("REPORT_ID"), rows.getLong("PLAN_ID"),
                rows.getString("PLAN_DATE_TEXT"), "Y".equals(rows.getString("IS_REST")),
                rows.getInt("CONFIRMED") == 1,
                rows.getInt("TARGET_COUNT"), rows.getInt("DONE_COUNT"),
                rows.getInt("IMPORTANT_COUNT"), rows.getInt("IMPORTANT_DONE"),
                rows.getInt("HANDOVER_COUNT"), rows.getInt("POINT_CHANGE"),
                rows.getInt("POINT_AFTER"), rows.getInt("STREAK_AFTER"),
                rows.getInt("LEVEL_BEFORE"), rows.getInt("LEVEL_AFTER"),
                rows.getString("SETTLE_TYPE"), rows.getString("SETTLED_AT_TEXT"), List.of());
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
