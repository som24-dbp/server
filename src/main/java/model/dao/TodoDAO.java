package model.dao;

import java.io.IOException;
import java.io.InputStream;
import java.sql.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.apache.ibatis.io.Resources;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;
import org.apache.ibatis.session.SqlSessionFactoryBuilder;

import model.dto.TodoInput;
import model.dto.TodoListItem;

public class TodoDAO {
    private static final String MAPPER = "mybatis.mapper.TodoMapper.";
    private final SqlSessionFactory factory;

    public TodoDAO() throws IOException {
        // 교재 CommentRepository1처럼 설정에서 SqlSessionFactory를 만듦
        try (InputStream input = Resources.getResourceAsStream("mybatis/config/mybatis-config.xml")) {
            factory = new SqlSessionFactoryBuilder().build(input);
        }
    }

    public SqlSession openSession() {
        return factory.openSession();
    }

    public List<TodoListItem> findPersonalTodos(long userId) {
        return findPersonalTodos(userId, null, null, null, null);
    }

    public List<TodoListItem> findPersonalTodos(long userId, String keyword, Long categoryId, Integer importance, String status) {
        Map<String, Object> filters = new HashMap<>();
        filters.put("userId", userId);
        filters.put("keyword", keyword == null ? null : keyword.strip());
        filters.put("categoryId", categoryId);
        filters.put("importance", importance);
        filters.put("status", status);

        try (SqlSession session = openSession()) {
            return session.selectList(MAPPER + "findPersonalTodos", filters);
        }
    }

    public Long lockPersonalOwner(SqlSession session, long todoId) {
        return session.selectOne(MAPPER + "lockPersonalOwner", todoId);
    }

    public boolean lockCategory(SqlSession session, long userId, long categoryId) {
        return session.selectOne(MAPPER + "lockCategory",
                Map.of("userId", userId, "categoryId", categoryId)) != null;
    }

    public long insert(SqlSession session, long userId, TodoInput input) {
        long todoId = session.selectOne(MAPPER + "nextTodoId");
        session.insert(MAPPER + "insertTodo", writeValues(userId, todoId, input));
        return todoId;
    }

    public void update(SqlSession session, long userId, long todoId, TodoInput input) {
        session.update(MAPPER + "updateTodo", writeValues(userId, todoId, input));
    }

    public void updateStatus(SqlSession session, long userId, long todoId, String status) {
        session.update(MAPPER + "updateStatus", Map.of("userId", userId, "todoId", todoId, "status", status));
        if ("COMPLETED".equals(status)) {
            session.update(MAPPER + "closePendingPasses", todoId);
        }
    }

    public void delete(SqlSession session, long userId, long todoId) {
        // Manager가 소유권을 확인한 뒤 같은 세션에서 두 DELETE를 실행
        session.delete(MAPPER + "deleteUnsettledPlanItems", todoId);
        session.delete(MAPPER + "deleteTodo", Map.of("userId", userId, "todoId", todoId));
    }

    public TodoListItem findById(SqlSession session, long userId, long todoId) {
        return session.selectOne(MAPPER + "findPersonalTodo",
                Map.of("userId", userId, "todoId", todoId));
    }

    private Map<String, Object> writeValues(long userId, long todoId, TodoInput input) {
        Map<String, Object> values = new HashMap<>();
        
        values.put("userId", userId);
        values.put("todoId", todoId);
        values.put("title", input.title());
        values.put("description", input.description());
        values.put("importance", input.importance());
        values.put("dueDate", input.dueDate() == null ? null : Date.valueOf(input.dueDate()));
        values.put("categoryId", input.categoryId());
        
        return values;
    }
}