package model.dao;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

import model.dto.HomeSummary;

public class HomeDAO {

    public HomeSummary find(Connection conn, long userId) throws SQLException {
        // 오늘(한국 시간, 오전 4시 경계) 계획 요약과 대기 중인 받은 패스 수를 한 번에 조회
        String sql = """
                SELECT u.USER_ID, u.NICKNAME, u.CHARACTER_TYPE,
                       u.CHAR_LEVEL, u.GROWTH_POINT, u.STREAK_DAYS,
                       TO_CHAR(d.TODAY, 'YYYY-MM-DD') AS TODAY_TEXT,
                       p.PLAN_ID, p.IS_REST,
                       CASE WHEN p.CONFIRMED_AT IS NULL THEN 0 ELSE 1 END AS CONFIRMED,
                       CASE WHEN EXISTS (
                           SELECT 1 FROM DAILY_REPORT r WHERE r.PLAN_ID = p.PLAN_ID
                       ) THEN 1 ELSE 0 END AS SETTLED,
                       (SELECT COUNT(*) FROM PLAN_ITEM pi
                        WHERE pi.PLAN_ID = p.PLAN_ID AND pi.RESULT <> 'HANDED_OVER') AS TARGET,
                       (SELECT COUNT(*) FROM PLAN_ITEM pi
                        LEFT JOIN TODO t ON t.TODO_ID = pi.TODO_ID
                        WHERE pi.PLAN_ID = p.PLAN_ID
                          AND (pi.RESULT = 'DONE'
                               OR (pi.RESULT = 'PENDING' AND t.STATUS = 'COMPLETED'))) AS DONE,
                       (SELECT COUNT(*) FROM PLAN_ITEM pi
                        WHERE pi.PLAN_ID = p.PLAN_ID AND pi.RESULT = 'HANDED_OVER') AS HANDOVER,
                       (SELECT COUNT(*) FROM TASK_PASS tp
                        WHERE tp.TO_USER_ID = u.USER_ID AND tp.PASS_STATUS = 'PENDING') AS PENDING_PASS
                FROM USER_INFO u
                CROSS JOIN (
                    SELECT TRUNC(CAST(SYSTIMESTAMP AT TIME ZONE 'Asia/Seoul' AS DATE) - 4/24) AS TODAY
                    FROM DUAL
                ) d
                LEFT JOIN DAILY_PLAN p ON p.USER_ID = u.USER_ID AND p.PLAN_DATE = d.TODAY
                WHERE u.USER_ID = ?
                """;

        try (PreparedStatement statement = conn.prepareStatement(sql)) {
            statement.setLong(1, userId);

            try (ResultSet rows = statement.executeQuery()) {
                if (!rows.next()) {
                    return null;
                }

                long planId = rows.getLong("PLAN_ID");
                Long plan = rows.wasNull() ? null : planId;

                return new HomeSummary(
                        rows.getLong("USER_ID"), rows.getString("NICKNAME"),
                        rows.getString("CHARACTER_TYPE"), rows.getInt("CHAR_LEVEL"),
                        rows.getInt("GROWTH_POINT"), rows.getInt("STREAK_DAYS"),
                        rows.getString("TODAY_TEXT"), plan, rows.getInt("CONFIRMED") == 1,
                        "Y".equals(rows.getString("IS_REST")), rows.getInt("SETTLED") == 1,
                        rows.getInt("TARGET"), rows.getInt("DONE"), rows.getInt("HANDOVER"),
                        rows.getInt("PENDING_PASS"));
            }
        }
    }
}
