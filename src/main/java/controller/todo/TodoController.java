package controller.todo;

import java.io.IOException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.Map;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import jakarta.servlet.ServletException;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

import model.dao.TodoDAO;
import model.dto.TodoInput;
import model.dto.TodoListItem;
import model.service.TodoManager;
import model.service.TodoManager.RequestError;

@WebServlet({"/api/todos", "/api/todos/*"})
public class TodoController extends HttpServlet {
    private static final long serialVersionUID = 1L;
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    private final ObjectMapper mapper = new ObjectMapper();
    private TodoManager manager;

    @Override
    public void init() throws ServletException {
        try {
            manager = new TodoManager(new TodoDAO());
        } catch (Exception e) {
            throw new ServletException("투두 API의 MyBatis 설정을 읽지 못했습니다.", e);
        }
    }

    @Override
    protected void service(HttpServletRequest request, HttpServletResponse response)
            throws ServletException, IOException {
        // 팀 pom.xml의 Servlet API 6.0에서는 PATCH를 service에서 연결
        if ("PATCH".equals(request.getMethod())) {
            handle(request, response);
            return;
        }
        super.service(request, response);
    }

    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        handle(request, response);
    }

    @Override
    protected void doPost(HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        handle(request, response);
    }

    @Override
    protected void doPut(HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        handle(request, response);
    }

    @Override
    protected void doDelete(HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        handle(request, response);
    }

    private void handle(HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        // 카테고리와 같은 서버 세션에서 회원 ID 읽음
        HttpSession session = request.getSession(false);
        if (session == null || !(session.getAttribute("userId") instanceof Long userId)) {
            writeError(response, 401, "UNAUTHENTICATED", "로그인이 필요합니다.");
            return;
        }

        try {
            String path = request.getPathInfo();

            switch (request.getMethod()) {
                case "GET", "HEAD" -> {
                    requireCollectionPath(path);
                    writeJson(response, 200, manager.list(
                            userId, request.getParameter("keyword"),
                            optionalId(request.getParameter("categoryId")),
                            optionalImportance(request.getParameter("importance")),
                            request.getParameter("status"))
                            .stream().map(this::toJson).toList());
                }
                case "POST" -> {
                    requireCollectionPath(path);
                    writeJson(response, 201, toJson(manager.save(userId, null, readInput(request))));
                }
                case "PUT" -> {
                    long id = readTodoId(path, "");
                    writeJson(response, 200, toJson(manager.save(userId, id, readInput(request))));
                }
                case "PATCH" -> {
                    long id = readTodoId(path, "/status");
                    writeJson(response, 200, toJson(manager.changeStatus(
                            userId, id, text(readObject(request), "status"))));
                }
                case "DELETE" -> {
                    manager.delete(userId, readTodoId(path, ""));
                    response.setStatus(HttpServletResponse.SC_NO_CONTENT);
                }
                default -> throw new RequestError(
                        405, "METHOD_NOT_ALLOWED", "지원하지 않는 요청입니다.");
            }
        } catch (RequestError e) {
            writeError(response, e.status(), e.code(), e.getMessage());
        } catch (IllegalArgumentException e) {
            writeError(response, 400, "VALIDATION_ERROR", e.getMessage());
        } catch (RuntimeException e) {
            log("개인 투두 처리 실패", e);
            writeError(response, 500, "INTERNAL_ERROR", "투두 요청을 처리하지 못했습니다.");
        }
    }

    private void requireCollectionPath(String path) {
        if (path != null) {
            throw new RequestError(404, "NOT_FOUND", "요청한 주소를 찾을 수 없습니다.");
        }
    }

    private long readTodoId(String path, String suffix) {
        if (path == null || !path.matches("/[^/]+" + suffix)) {
            throw new RequestError(404, "NOT_FOUND", "요청한 주소를 찾을 수 없습니다.");
        }
        return positiveId(path.substring(1, path.length() - suffix.length()));
    }

    private Long optionalId(String value) {
        return value == null ? null : positiveId(value);
    }

    private long positiveId(String value) {
        try {
            long id = Long.parseLong(value);
            if (id > 0 && value.matches("[0-9]+")) {
                return id;
            }
        } catch (NumberFormatException e) {
            // Long 범위를 벗어난 경우에도 같은 입력 오류
        }
        throw new IllegalArgumentException("ID는 양의 정수여야 합니다.");
    }

    private Integer optionalImportance(String value) {
        if (value == null) {
            return null;
        }
        try {
            return Integer.valueOf(value);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("중요도는 1~5 사이의 정수여야 합니다.");
        }
    }

    private TodoInput readInput(HttpServletRequest request) throws IOException {
        JsonNode body = readObject(request);
        String dueDate = text(body, "dueDate");
        JsonNode category = body.get("categoryId");
        JsonNode importance = body.get("importance");

        if (category != null && !category.isNull()
                && !category.isTextual() && !category.isIntegralNumber()) {
            throw new IllegalArgumentException("카테고리 ID는 양의 정수여야 합니다.");
        }
        if (importance != null && !importance.isNull()
                && (!importance.isIntegralNumber() || !importance.canConvertToInt())) {
            throw new IllegalArgumentException("중요도는 1~5 사이의 정수여야 합니다.");
        }

        try {
            return new TodoInput(text(body, "title"), text(body, "description"),
                    importance == null || importance.isNull() ? null : importance.intValue(),
                    dueDate == null ? null : LocalDate.parse(dueDate),
                    category == null || category.isNull() ? null : positiveId(category.asText()));
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("마감일은 YYYY-MM-DD 형식이어야 합니다.");
        }
    }

    private JsonNode readObject(HttpServletRequest request) throws IOException {
        String type = request.getContentType();
        if (type == null || !"application/json".equalsIgnoreCase(type.split(";", 2)[0].trim())) {
            throw new RequestError(415, "UNSUPPORTED_MEDIA_TYPE", "JSON 요청이 필요합니다.");
        }

        try {
            JsonNode body = mapper.readTree(request.getInputStream());
            if (body != null && body.isObject()) {
                return body;
            }
        } catch (JsonProcessingException e) {
            // JSON이 깨졌거나 객체가 아니면 같은 입력 오류로 응답
        }
        throw new IllegalArgumentException("JSON 객체를 보내 주세요.");
    }

    private String text(JsonNode body, String field) {
        JsonNode value = body.get(field);
        if (value == null || value.isNull()) {
            return null;
        }
        if (!value.isTextual()) {
            throw new IllegalArgumentException(field + " 필드는 문자열이어야 합니다.");
        }
        return value.textValue();
    }

    private ObjectNode toJson(TodoListItem todo) {
        ObjectNode result = mapper.createObjectNode();
        result.put("id", todo.getId().toString());
        result.put("title", todo.getTitle());
        result.put("description", todo.getDescription());
        result.put("status", todo.getStatus());
        result.put("importance", todo.getImportance());
        result.put("dueDate", todo.getDueDate() == null ? null : todo.getDueDate().toString());
        result.put("createdAt", seoulTime(todo.getCreatedAt()));
        result.put("completedAt", seoulTime(todo.getCompletedAt()));
        result.put("priorityScore", todo.getPriorityScore());
        result.put("important", todo.getPriorityScore() >= 55);
        result.put("inTodayPlan", todo.getInTodayPlan() == 1);
        result.putNull("team");

        ObjectNode owner = result.putObject("owner");
        owner.put("id", todo.getOwnerId().toString());
        owner.put("nickname", todo.getOwnerNickname());

        if (todo.getCategoryId() == null) {
            result.putNull("category");
        } else {
            ObjectNode category = result.putObject("category");
            category.put("id", todo.getCategoryId().toString());
            category.put("name", todo.getCategoryName());
        }

        return result;
    }

    private String seoulTime(String time) {
        return time == null ? null : LocalDateTime.parse(time).atZone(SEOUL)
                .toOffsetDateTime().toString();
    }

    private void writeError(HttpServletResponse response, int status, String code, String message)
            throws IOException {
        writeJson(response, status, Map.of("code", code, "message", message, "details", Map.of()));
    }

    private void writeJson(HttpServletResponse response, int status, Object body)
            throws IOException {
        response.setStatus(status);
        response.setContentType("application/json;charset=UTF-8");
        mapper.writeValue(response.getWriter(), body);
    }
}