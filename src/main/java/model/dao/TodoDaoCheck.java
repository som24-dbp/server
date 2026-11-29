package model.dao;

import java.util.List;

import model.dto.TodoListItem;

public class TodoDaoCheck {
    public static void main(String[] args) throws Exception {
        if (args.length != 1) {
            System.out.println("Program arguments에 테스트 회원의 USER_ID를 입력하세요.");
            return;
        }

        long userId = Long.parseLong(args[0]);
        TodoDAO dao = new TodoDAO();
        List<TodoListItem> todos = dao.findPersonalTodos(userId);

        // SQL Developer 결과와 ID, 제목, 점수를 비교
        System.out.println("개인 투두 조회 건수: " + todos.size());
        for (TodoListItem todo : todos) {
            System.out.println(todo.getId() + " - " + todo.getTitle() + " - 점수: " + todo.getPriorityScore());
        }
        
        // 검색어, 카테고리, 중요도, 상태 조건을 함께 적용
        List<TodoListItem> filteredTodos = dao.findPersonalTodos(userId, "네트워크", 1L, 4, "IN_PROGRESS");

        System.out.println("검색 결과 건수: " + filteredTodos.size());
        for (TodoListItem todo : filteredTodos) {
            System.out.println(todo.getId() + " - " + todo.getTitle());
        }
    }
        
}