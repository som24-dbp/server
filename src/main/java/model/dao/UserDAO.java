package model.dao;

import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;

import model.domain.User;

public class UserDAO {

    private static final String SELECT_USER =
            "SELECT USER_ID, EMAIL, NICKNAME, CHARACTER_TYPE, "
            + "CHAR_LEVEL, GROWTH_POINT, STREAK_DAYS, LAST_SETTLED_DATE "
            + "FROM USER_INFO ";

    public User findUserByEmail(String email) throws SQLException {
        return findUser(SELECT_USER + "WHERE EMAIL = ?", email);
    }

    public User findUserByGoogleSub(String googleSub) throws SQLException {
        return findUser(SELECT_USER + "WHERE GOOGLE_SUB = ?", googleSub);
    }

    private User findUser(String sql, String value) throws SQLException {
        JDBCUtil jdbcUtil = new JDBCUtil();
        jdbcUtil.setSqlAndParameters(sql, new Object[] { value });

        try {
            ResultSet rs = jdbcUtil.executeQuery();

            if (rs == null) {
                throw new SQLException("회원 조회 SQL을 실행하지 못했습니다.");
            }

            if (!rs.next()) {
                return null;
            }

            User user = new User();
            user.setId(rs.getLong("USER_ID"));
            user.setEmail(rs.getString("EMAIL"));
            user.setNickname(rs.getString("NICKNAME"));
            user.setCharacterType(rs.getString("CHARACTER_TYPE"));
            user.setCharLevel(rs.getInt("CHAR_LEVEL"));
            user.setGrowthPoint(rs.getInt("GROWTH_POINT"));
            user.setStreakDays(rs.getInt("STREAK_DAYS"));

            Date lastSettledDate = rs.getDate("LAST_SETTLED_DATE");
            if (lastSettledDate != null) {
                user.setLastSettledDate(lastSettledDate.toLocalDate());
            }

            return user;
        } finally {
            jdbcUtil.close();
        }
    }

    public int createGoogleUser(String googleSub, String email) throws Exception {
        String sql = "INSERT INTO USER_INFO (USER_ID, GOOGLE_SUB, EMAIL) "
                + "VALUES (SEQ_USER.NEXTVAL, ?, ?)";

        JDBCUtil jdbcUtil = new JDBCUtil();
        jdbcUtil.setSqlAndParameters(sql, new Object[] { googleSub, email });

        try {
            int inserted = jdbcUtil.executeUpdate();
            jdbcUtil.commit();
            return inserted;
        } catch (Exception e) {
            jdbcUtil.rollback();
            throw e;
        } finally {
            jdbcUtil.close();
        }
    }
}