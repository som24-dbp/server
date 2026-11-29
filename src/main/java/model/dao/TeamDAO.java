package model.dao;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

import model.dto.TeamSummary;

public class TeamDAO {
    // 팀에 속한 회원에게만 반환하는 팀 요약 조회문
    private static final String SUMMARY_SQL = """
            SELECT t.TEAM_ID, t.TEAM_NAME, t.INVITE_CODE, t.LEADER_ID,
                   u.NICKNAME AS LEADER_NICKNAME,
                   TO_CHAR(t.CREATED_AT, 'YYYY-MM-DD"T"HH24:MI:SS') AS CREATED_AT_TEXT,
                   CASE WHEN t.LEADER_ID = m.USER_ID THEN 'LEADER' ELSE 'MEMBER' END AS MY_ROLE,
                   (SELECT COUNT(*) FROM TEAM_MEMBER tm WHERE tm.TEAM_ID = t.TEAM_ID)
                       AS MEMBER_COUNT,
                   (SELECT COUNT(*) FROM TODO d WHERE d.TEAM_ID = t.TEAM_ID)
                       AS TASK_COUNT,
                   (SELECT COUNT(*) FROM TODO d
                    WHERE d.TEAM_ID = t.TEAM_ID AND d.STATUS = 'COMPLETED')
                       AS COMPLETED_TASK_COUNT
            FROM TEAM t
            JOIN TEAM_MEMBER m ON m.TEAM_ID = t.TEAM_ID
            JOIN USER_INFO u ON u.USER_ID = t.LEADER_ID
            WHERE m.USER_ID = ?
            """;

    public List<TeamSummary> findByUserId(Connection connection, long userId) throws SQLException {
        String sql = SUMMARY_SQL + "ORDER BY t.CREATED_AT DESC, t.TEAM_ID DESC";
        List<TeamSummary> teams = new ArrayList<>();

        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, userId);
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    teams.add(readSummary(rows));
                }
            }
        }
        return teams;
    }

    public TeamSummary findForMember(Connection connection, long userId, long teamId)
            throws SQLException {
        String sql = SUMMARY_SQL + "AND t.TEAM_ID = ?";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, userId);
            statement.setLong(2, teamId);
            try (ResultSet rows = statement.executeQuery()) {
                return rows.next() ? readSummary(rows) : null;
            }
        }
    }

    public Long findByInviteCode(Connection connection, String inviteCode) throws SQLException {
        String sql = "SELECT TEAM_ID FROM TEAM WHERE INVITE_CODE = ?";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, inviteCode);
            try (ResultSet rows = statement.executeQuery()) {
                return rows.next() ? rows.getLong("TEAM_ID") : null;
            }
        }
    }

    public long insertTeam(Connection connection, long leaderId, String name, String inviteCode)
            throws SQLException {
        long teamId;

        // Oracle 시퀀스에서 생성할 팀 ID 발급
        try (PreparedStatement statement =
                     connection.prepareStatement("SELECT SEQ_TEAM.NEXTVAL FROM DUAL");
             ResultSet rows = statement.executeQuery()) {
            if (!rows.next()) {
                throw new SQLException("팀 ID를 발급받지 못했습니다.");
            }
            teamId = rows.getLong(1);
        }

        String sql = """
                INSERT INTO TEAM (TEAM_ID, TEAM_NAME, INVITE_CODE, LEADER_ID, CREATED_AT)
                VALUES (?, ?, ?, ?, CAST(SYSTIMESTAMP AT TIME ZONE 'Asia/Seoul' AS DATE))
                """;

        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, teamId);
            statement.setString(2, name);
            statement.setString(3, inviteCode);
            statement.setLong(4, leaderId);
            statement.executeUpdate();
        }
        return teamId;
    }

    public int addMember(Connection connection, long teamId, long userId) throws SQLException {
        // 기존 팀원의 중복 등록 방지
        String sql = """
                INSERT INTO TEAM_MEMBER (TEAM_ID, USER_ID, JOINED_AT)
                SELECT ?, ?, CAST(SYSTIMESTAMP AT TIME ZONE 'Asia/Seoul' AS DATE)
                FROM DUAL
                WHERE NOT EXISTS (
                    SELECT 1 FROM TEAM_MEMBER WHERE TEAM_ID = ? AND USER_ID = ?
                )
                """;

        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, teamId);
            statement.setLong(2, userId);
            statement.setLong(3, teamId);
            statement.setLong(4, userId);
            return statement.executeUpdate();
        }
    }

    private TeamSummary readSummary(ResultSet rows) throws SQLException {
        return new TeamSummary(
                rows.getLong("TEAM_ID"), rows.getString("TEAM_NAME"),
                rows.getString("INVITE_CODE"), rows.getLong("LEADER_ID"),
                rows.getString("LEADER_NICKNAME"), rows.getString("CREATED_AT_TEXT"),
                rows.getString("MY_ROLE"), rows.getInt("MEMBER_COUNT"),
                rows.getInt("TASK_COUNT"), rows.getInt("COMPLETED_TASK_COUNT"));
    }
}