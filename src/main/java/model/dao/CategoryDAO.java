package model.dao;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

import model.dto.CategoryListItem;

public class CategoryDAO {

    public List<CategoryListItem> findByUserId(Connection connection, long userId)
            throws SQLException {
        // USER_ID로 조건을 걸어 해당 회원의 카테고리만 조회
        String sql = "SELECT CATEGORY_ID, CATEGORY_NAME "
                   + "FROM CATEGORY WHERE USER_ID = ? "
                   + "ORDER BY CATEGORY_ID";

        List<CategoryListItem> categories = new ArrayList<>();

        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, userId);

            try (ResultSet rows = statement.executeQuery()) {
                // UserDAO.findUserList()처럼 한 행씩 객체로 바꿔 담음
                while (rows.next()) {
                    CategoryListItem category = new CategoryListItem(
                            rows.getLong("CATEGORY_ID"),
                            rows.getString("CATEGORY_NAME")
                    );
                    categories.add(category);
                }
            }
        }

        // 조회 결과가 없으면 빈 리스트를 반환
        return categories;
    }

    public CategoryListItem insert(Connection connection, long userId, String name)
            throws SQLException {
        // UserDAO.create()처럼 INSERT를 실행!
        // 새 카테고리 ID는 Oracle 시퀀스에서 발급
        String sql = "INSERT INTO CATEGORY (CATEGORY_ID, CATEGORY_NAME, USER_ID) "
                   + "VALUES (SEQ_CATEGORY.NEXTVAL, ?, ?)";

        // JDBCUtil처럼 등록 후 돌려받을 ID 컬럼을 지정!
        try (PreparedStatement statement =
                connection.prepareStatement(sql, new String[] {"CATEGORY_ID"})) {
            statement.setString(1, name);
            statement.setLong(2, userId);

            if (statement.executeUpdate() != 1) {
                throw new SQLException("카테고리 한 건을 등록하지 못했습니다.");
            }

            try (ResultSet keys = statement.getGeneratedKeys()) {
                if (!keys.next()) {
                    throw new SQLException("생성된 카테고리 ID를 읽지 못했습니다.");
                }

                return new CategoryListItem(keys.getLong(1), name);
            }
        }
    }
    
    public int updateName(Connection connection, long userId, long categoryId, String name)
            throws SQLException {
        // 카테고리 ID와 소유자 ID가 모두 맞는 행의 이름만 수정
        String sql = "UPDATE CATEGORY SET CATEGORY_NAME = ? "
                   + "WHERE CATEGORY_ID = ? AND USER_ID = ?";

        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, name);
            statement.setLong(2, categoryId);
            statement.setLong(3, userId);

            // 한 행을 수정하면 1, 이 회원의 카테고리 중 일치하는 행이 없으면 0
            return statement.executeUpdate();
        }
    }
    
    public int delete(Connection connection, long userId, long categoryId)
            throws SQLException {
        // 내 카테고리이면서 연결된 투두가 없는 경우에만 삭제
        String sql = "DELETE FROM CATEGORY "
                   + "WHERE CATEGORY_ID = ? AND USER_ID = ? "
                   + "AND NOT EXISTS ("
                   + "    SELECT 1 FROM TODO WHERE TODO.CATEGORY_ID = CATEGORY.CATEGORY_ID"
                   + ")";

        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, categoryId);
            statement.setLong(2, userId);

            // 삭제했으면 1, 조건에 맞는 행이 없으면 0을 반환
            return statement.executeUpdate();
        }
    }
    
    public boolean exists(Connection connection, long userId, long categoryId)
            throws SQLException {
        // 현재 회원 소유의 카테고리 중 해당 ID가 있는지 확인
        String sql = "SELECT 1 FROM CATEGORY WHERE CATEGORY_ID = ? AND USER_ID = ?";

        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, categoryId);
            statement.setLong(2, userId);

            try (ResultSet rows = statement.executeQuery()) {
                return rows.next();
            }
        }
    }
}