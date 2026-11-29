package model.service;

import java.util.List;
import java.util.Set;

import org.apache.ibatis.session.SqlSession;

import model.dao.TodoDAO;
import model.dto.TodoInput;
import model.dto.TodoListItem;

public class TodoManager {
    private static final Set<String> STATUSES = Set.of("PLANNED", "IN_PROGRESS", "COMPLETED");
    private final TodoDAO dao;

    public TodoManager(TodoDAO dao) {
        this.dao = dao;
    }

    public List<TodoListItem> list(long userId, String keyword, Long categoryId, Integer importance, String status) {
        if (importance != null) {
            validateImportance(importance);
        }
        if (status != null) {
            validateStatus(status);
        }
        return dao.findPersonalTodos(userId, keyword, categoryId, importance, status);
    }

    public TodoListItem save(long userId, Long todoId, TodoInput input) {
        TodoInput validated = validateInput(input);

        try (SqlSession session = dao.openSession()) {
            if (todoId != null) {
                requireOwner(session, userId, todoId);
            }
            if (validated.categoryId() != null
                    && !dao.lockCategory(session, userId, validated.categoryId())) {
                throw new RequestError(403, "FORBIDDEN", "내 카테고리만 선택할 수 있습니다.");
            }

            long savedId;
            if (todoId == null) {
                savedId = dao.insert(session, userId, validated);
            } else {
                dao.update(session, userId, todoId, validated);
                savedId = todoId;
            }

            return readAndCommit(session, userId, savedId);
        }
    }

    public TodoListItem changeStatus(long userId, long todoId, String status) {
        validateStatus(status);
        try (SqlSession session = dao.openSession()) {
            requireOwner(session, userId, todoId);
            dao.updateStatus(session, userId, todoId, status);
            return readAndCommit(session, userId, todoId);
        }
    }

    public void delete(long userId, long todoId) {
        try (SqlSession session = dao.openSession()) {
            requireOwner(session, userId, todoId);
            dao.delete(session, userId, todoId);
            // 미결산 계획 항목과 투두 삭제를 한 번에 확정
            session.commit();
        }
    }

    private TodoListItem readAndCommit(SqlSession session, long userId, long todoId) {
        TodoListItem todo = dao.findById(session, userId, todoId);
        if (todo == null) {
            throw new IllegalStateException("저장된 투두를 다시 읽지 못했습니다.");
        }

        // 중간에 실패하면 커밋 없이 세션이 닫혀 변경이 롤백
        session.commit();
        return todo;
    }

    private void requireOwner(SqlSession session, long userId, long todoId) {
        Long ownerId = dao.lockPersonalOwner(session, todoId);
        if (ownerId == null) {
            throw new RequestError(404, "NOT_FOUND", "개인 투두를 찾을 수 없습니다.");
        }
        if (ownerId != userId) {
            throw new RequestError(403, "FORBIDDEN", "본인 투두만 변경할 수 있습니다.");
        }
    }

    private TodoInput validateInput(TodoInput input) {
        String title = input.title() == null ? "" : input.title().strip();
        if (title.isEmpty() || title.codePointCount(0, title.length()) > 200) {
            throw new IllegalArgumentException("제목은 1~200자로 입력해 주세요.");
        }

        String description = input.description();
        if (description != null && description.codePointCount(0, description.length()) > 2000) {
            throw new IllegalArgumentException("설명은 2,000자 이하여야 합니다.");
        }

        int importance = input.importance() == null ? 3 : input.importance();
        validateImportance(importance);
        return new TodoInput(title, description, importance, input.dueDate(), input.categoryId());
    }

    private void validateImportance(int importance) {
        if (importance < 1 || importance > 5) {
            throw new IllegalArgumentException("중요도는 1~5 사이여야 합니다.");
        }
    }

    private void validateStatus(String status) {
        if (status == null || !STATUSES.contains(status)) {
            throw new IllegalArgumentException("투두 상태가 올바르지 않습니다.");
        }
    }

    public static class RequestError extends RuntimeException {
        private static final long serialVersionUID = 1L;
        private final int status;
        private final String code;

        public RequestError(int status, String code, String message) {
            super(message);
            this.status = status;
            this.code = code;
        }

        public int status() {
            return status;
        }

        public String code() {
            return code;
        }
    }
}