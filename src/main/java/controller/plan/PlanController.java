package controller.plan;

import java.io.IOException;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import controller.user.UserSessionUtils;
import jakarta.servlet.ServletException;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import model.dao.ConnectionManager;
import model.domain.DailyPlan;
import model.domain.PlanItem;
import model.dto.PlanCandidate;
import model.service.PlanManager;
import model.service.PlanManager.TodayView;
import model.service.TeamManager.RequestError;

@WebServlet({"/api/plans/today", "/api/plans/today/*"})
public class PlanController extends HttpServlet {
    private static final long serialVersionUID = 1L;
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    private final ObjectMapper mapper = new ObjectMapper();
    private ConnectionManager connectionManager;
    private PlanManager plans;

    @Override
    public void init() throws ServletException {
        try {
            connectionManager = new ConnectionManager();
            plans = new PlanManager(connectionManager);
        } catch (RuntimeException e) {
            throw new ServletException("계획 API의 DB 연결을 준비하지 못했습니다.", e);
        }
    }

    @Override
    protected void service(HttpServletRequest request, HttpServletResponse response)
            throws ServletException, IOException {
        Long userId = UserSessionUtils.getLoginUserId(request.getSession(false));

        if (userId == null) {
            writeError(response, 401, "UNAUTHENTICATED", "로그인이 필요합니다.");
            return;
        }

        String path = request.getPathInfo() == null ? "" : request.getPathInfo();
        String route = request.getMethod() + " " + path;

        try {
            TodayView result = switch (route) {
                case "GET ", "HEAD " -> plans.getToday(userId);
                case "POST /confirm" ->
                        plans.confirm(userId, readIds(readObject(request), "todoIds"));
                case "POST /items" ->
                        plans.addItem(userId, positiveId(readObject(request).path("todoId")));
                case "POST /rest" -> plans.markRest(userId);
                case "DELETE /rest" -> plans.cancelRest(userId);
                default -> throw new RequestError(404, "NOT_FOUND", "요청한 주소를 찾을 수 없습니다.");
            };

            writeJson(response, 200, todayJson(result));
        } catch (RequestError e) {
            writeError(response, e.status, e.code, e.getMessage());
        } catch (IllegalArgumentException e) {
            writeError(response, 400, "VALIDATION_ERROR", e.getMessage());
        } catch (SQLException e) {
            log("계획 API DB 처리 실패", e);
            writeError(response, 500, "INTERNAL_ERROR", "계획 요청을 처리하지 못했습니다.");
        }
    }

    private List<Long> readIds(JsonNode body, String key) {
        JsonNode values = body.path(key);

        if (!values.isArray()) {
            throw new IllegalArgumentException(key + " 배열을 보내 주세요.");
        }

        List<Long> ids = new ArrayList<>();
        for (JsonNode value : values) {
            ids.add(positiveId(value));
        }
        return ids;
    }

    private long positiveId(JsonNode value) {
        String text = value.asText();

        if ((value.isTextual() || value.isIntegralNumber()) && text.matches("[0-9]{1,18}")) {
            long id = Long.parseLong(text);
            if (id > 0) {
                return id;
            }
        }

        throw new IllegalArgumentException("ID는 양의 정수여야 합니다.");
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
            // 올바르지 않은 JSON의 입력 오류 처리
        }

        throw new IllegalArgumentException("JSON 객체를 보내 주세요.");
    }

    private ObjectNode todayJson(TodayView view) {
        DailyPlan plan = view.plan();
        ObjectNode result = mapper.createObjectNode();

        if (plan.id() == null) {
            result.putNull("planId");
        } else {
            result.put("planId", Long.toString(plan.id()));
        }
        result.put("date", plan.date());
        result.put("rest", plan.rest());
        result.put("confirmed", plan.confirmed());
        result.put("confirmedAt", seoulTime(plan.confirmedAt()));
        result.put("settled", plan.settled());

        ArrayNode items = result.putArray("items");
        for (PlanItem item : plan.items()) {
            ObjectNode node = items.addObject();
            node.put("id", Long.toString(item.id()));
            putId(node, "todoId", item.todoId());
            putId(node, "teamId", item.teamId());
            node.put("title", item.title());
            if (item.scoreSnapshot() == null) {
                node.putNull("scoreSnapshot");
            } else {
                node.put("scoreSnapshot", item.scoreSnapshot());
            }
            node.put("important", item.important());
            node.put("addedLate", item.addedLate());
            node.put("result", item.result());
            node.put("todoStatus", item.todoStatus());
        }

        ArrayNode candidates = result.putArray("candidates");
        for (PlanCandidate todo : view.candidates()) {
            ObjectNode node = candidates.addObject();
            node.put("id", Long.toString(todo.id()));
            node.put("title", todo.title());
            node.put("importance", todo.importance());
            node.put("dueDate", todo.dueDate());
            node.put("status", todo.status());
            node.put("priorityScore", todo.priorityScore());
            node.put("important", todo.priorityScore() >= 55);
            node.put("inTodayPlan", todo.inTodayPlan());
            node.put("carried", todo.carried());

            if (todo.categoryId() == null) {
                node.putNull("category");
            } else {
                ObjectNode category = node.putObject("category");
                category.put("id", Long.toString(todo.categoryId()));
                category.put("name", todo.categoryName());
            }

            if (todo.teamId() == null) {
                node.putNull("team");
            } else {
                ObjectNode team = node.putObject("team");
                team.put("id", Long.toString(todo.teamId()));
                team.put("name", todo.teamName());
            }
        }

        return result;
    }

    private void putId(ObjectNode node, String key, Long id) {
        if (id == null) {
            node.putNull(key);
        } else {
            node.put(key, Long.toString(id));
        }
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

    @Override
    public void destroy() {
        if (connectionManager != null) {
            try {
                connectionManager.close();
            } catch (RuntimeException e) {
                log("계획 API 연결 풀 종료 실패", e);
            }
        }
    }
}
