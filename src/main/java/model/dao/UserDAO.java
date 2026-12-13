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

    public User findUserById(long userId) throws SQLException {
        return findUser(SELECT_USER + "WHERE USER_ID = ?", userId);
    }

    // 로그인 확인용 비밀번호 해시 조회 (구글 회원은 null)
    public String findPasswordHash(String email) throws SQLException {
        JDBCUtil jdbcUtil = new JDBCUtil();
        jdbcUtil.setSqlAndParameters(
                "SELECT PASSWORD_HASH FROM USER_INFO WHERE EMAIL = ?", new Object[] { email });

        try {
            ResultSet rs = jdbcUtil.executeQuery();

            if (rs == null) {
                throw new SQLException("회원 조회 SQL을 실행하지 못했습니다.");
            }

            return rs.next() ? rs.getString("PASSWORD_HASH") : null;
        } finally {
            jdbcUtil.close();
        }
    }

    public int insert(String email, String passwordHash) throws Exception {
        String sql = "INSERT INTO USER_INFO (USER_ID, EMAIL, PASSWORD_HASH) "
                + "VALUES (SEQ_USER.NEXTVAL, ?, ?)";

        return update(sql, new Object[] { email, passwordHash });
    }

    public int updateSetup(long userId, String nickname, String characterType) throws Exception {
        String sql = "UPDATE USER_INFO SET NICKNAME = ?, CHARACTER_TYPE = ? WHERE USER_ID = ?";

        return update(sql, new Object[] { nickname, characterType, userId });
    }

    private int update(String sql, Object[] parameters) throws Exception {
        JDBCUtil jdbcUtil = new JDBCUtil();
        jdbcUtil.setSqlAndParameters(sql, parameters);

        try {
            int updated = jdbcUtil.executeUpdate();
            jdbcUtil.commit();
            return updated;
        } catch (Exception e) {
            jdbcUtil.rollback();
            throw e;
        } finally {
            jdbcUtil.close();
        }
    }

    private User findUser(String sql, Object value) throws SQLException {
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