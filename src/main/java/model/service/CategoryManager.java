package model.service;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;

import model.dao.CategoryDAO;
import model.dao.ConnectionManager;
import model.dto.CategoryListItem;

public class CategoryManager {
    private final ConnectionManager connectionManager;
    private final CategoryDAO categoryDAO = new CategoryDAO();

    public CategoryManager(ConnectionManager connectionManager) {
        this.connectionManager = connectionManager;
    }

    public List<CategoryListItem> list(long userId) throws SQLException {
        // 로그인한 회원의 ID를 DAO에 넘겨 해당 회원의 목록을 조회
        try (Connection connection = openConnection()) {
            return categoryDAO.findByUserId(connection, userId);
        }
    }

    public CategoryListItem create(long userId, String name) throws SQLException {
        // DB에 저장하기 전에 카테고리 이름의 앞뒤 공백과 길이를 확인
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("카테고리 이름을 입력해 주세요.");
        }

        String categoryName = validateName(name);
        if (categoryName.length() > 100) {
            throw new IllegalArgumentException("카테고리 이름은 100자 이하여야 합니다.");
        }

        try (Connection connection = openConnection()) {
            connection.setAutoCommit(false);

            try {
                // 등록하고 생성된 ID까지 읽은 뒤에 변경을 확정
                CategoryListItem created = categoryDAO.insert(connection, userId, categoryName);
                connection.commit();
                return created;
            } catch (SQLException | RuntimeException exception) {
                try {
                    connection.rollback();
                } catch (SQLException rollbackError) {
                    // 롤백도 실패하면 최초 오류에 그 원인을 함께 남김
                    exception.addSuppressed(rollbackError);
                }
                throw exception;
            }
        }
    }

    private Connection openConnection() throws SQLException {
        Connection connection = connectionManager.getConnection();

        // 팀 공용 ConnectionManager는 연결에 실패하면 null을 반환할 수 있음!
        if (connection == null) {
            throw new SQLException("DB 연결을 가져오지 못했습니다.");
        }

        return connection;
    }
    
    public CategoryListItem rename(long userId, long categoryId, String name)
            throws SQLException {
        String categoryName = validateName(name);

        try (Connection connection = openConnection()) {
            // 이름 수정은 UPDATE 한 번으로 끝나므로 성공한 변경은 자동 커밋한다.
            connection.setAutoCommit(true);

            int updated = categoryDAO.updateName(connection, userId, categoryId, categoryName);
            if (updated == 0) {
                // 로그인한 회원의 카테고리 목록에 해당 ID가 없다.
                return null;
            }

            return new CategoryListItem(categoryId, categoryName);
        }
    }

    private String validateName(String name) {
        // 등록과 수정에 같은 이름 검사 규칙을 적용
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("카테고리 이름을 입력해 주세요.");
        }

        String categoryName = name.strip();
        if (categoryName.length() > 100) {
            throw new IllegalArgumentException("카테고리 이름은 100자 이하여야 합니다.");
        }

        return categoryName;
    }
    
    public enum DeleteResult {
        DELETED,
        NOT_FOUND,
        IN_USE
    }

    public DeleteResult delete(long userId, long categoryId) throws SQLException {
        try (Connection connection = openConnection()) {
            // 삭제는 DELETE 한 번으로 처리하므로 성공한 변경은 자동 커밋
            connection.setAutoCommit(true);

            try {
                if (categoryDAO.delete(connection, userId, categoryId) == 1) {
                    return DeleteResult.DELETED;
                }
            } catch (SQLException e) {
                // 동시에 투두가 연결돼 Oracle의 외래 키 검사에서 막힌 경우
                if (e.getErrorCode() == 2292) {
                    return DeleteResult.IN_USE;
                }
                throw e;
            }

            // 삭제된 행이 0건이면, 현재 회원 소유의 카테고리가 남아 있는지 확인
            if (categoryDAO.exists(connection, userId, categoryId)) {
                return DeleteResult.IN_USE;
            }

            return DeleteResult.NOT_FOUND;
        }
    }
}