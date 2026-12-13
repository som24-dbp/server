package controller.report;

import java.io.IOException;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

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
import model.domain.DailyReport;
import model.domain.DailyReport.Item;
import model.service.SettlementManager;
import model.service.TeamManager.RequestError;

@WebServlet({"/api/day/finish", "/api/reports", "/api/reports/*"})
public class ReportController extends HttpServlet {
    private static final long serialVersionUID = 1L;
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    private static final Pattern DATE_PATH = Pattern.compile("/([0-9]{4}-[0-9]{2}-[0-9]{2})");
    private static final Pattern CARRY_PATH =
            Pattern.compile("/([0-9]{4}-[0-9]{2}-[0-9]{2})/carry");

    private final ObjectMapper mapper = new ObjectMapper();
    private ConnectionManager connectionManager;
    private SettlementManager settlements;

    @Override
    public void init() throws ServletException {
        try {
            connectionManager = new ConnectionManager();
            settlements = new SettlementManager(connectionManager);
        } catch (RuntimeException e) {
            throw new ServletException("성적표 API의 DB 연결을 준비하지 못했습니다.", e);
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

        String servletPath = request.getServletPath();
        String path = request.getPathInfo();
        String method = request.getMethod();

        try {
            if ("/api/day/finish".equals(servletPath)) {
                requireMethod(method, "POST");
                writeJson(response, 200, reportJson(settlements.finishToday(userId)));
            } else if (path == null) {
                requireMethod(method, "GET");
                ArrayNode list = mapper.createArrayNode();
                for (DailyReport report : settlements.getHistory(userId)) {
                    list.add(summaryJson(report));
                }
                writeJson(response, 200, list);
            } else if ("POST".equals(method)) {
                LocalDate date = readDate(match(CARRY_PATH, path).group(1));
                List<Long> itemIds = readIds(readObject(request), "itemIds");
                writeJson(response, 200, reportJson(settlements.carry(userId, date, itemIds)));
            } else {
                requireMethod(method, "GET");
                LocalDate date = readDate(match(DATE_PATH, path).group(1));
                writeJson(response, 200, reportJson(settlements.getReport(userId, date)));
            }
        } catch (RequestError e) {
            writeError(response, e.status, e.code, e.getMessage());
        } catch (IllegalArgumentException e) {
            writeError(response, 400, "VALIDATION_ERROR", e.getMessage());
        } catch (SQLException e) {
            log("성적표 API DB 처리 실패", e);
            writeError(response, 500, "INTERNAL_ERROR", "결산 요청을 처리하지 못했습니다.");
        }
    }

    private void requireMethod(String method, String expected) {
        if (!expected.equals(method) && !("GET".equals(expected) && "HEAD".equals(method))) {
            throw new RequestError(405, "METHOD_NOT_ALLOWED", "지원하지 않는 요청입니다.");
        }
    }

    private Matcher match(Pattern pattern, String path) {
        Matcher matcher = pattern.matcher(path == null ? "" : path);

        if (!matcher.matches()) {
            throw new RequestError(404, "NOT_FOUND", "요청한 주소를 찾을 수 없습니다.");
        }

        return matcher;
    }

    private LocalDate readDate(String value) {
        try {
            return LocalDate.parse(value);
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("날짜는 YYYY-MM-DD 형식이어야 합니다.");
        }
    }

    private List<Long> readIds(JsonNode body, String key) {
        JsonNode values = body.path(key);

        if (!values.isArray()) {
            throw new IllegalArgumentException(key + " 배열을 보내 주세요.");
        }

        List<Long> ids = new ArrayList<>();
        for (JsonNode value : values) {
            String text = value.asText();
            if ((!value.isTextual() && !value.isIntegralNumber()) || !text.matches("[0-9]{1,18}")
                    || Long.parseLong(text) <= 0) {
                throw new IllegalArgumentException("ID는 양의 정수여야 합니다.");
            }
            long id = Long.parseLong(text);
            if (!ids.contains(id)) {
                ids.add(id);
            }
        }

        return ids;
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

    private ObjectNode summaryJson(DailyReport report) {
        ObjectNode result = mapper.createObjectNode();
        result.put("id", Long.toString(report.id()));
        result.put("date", report.date());
        result.put("rest", report.rest());
        result.put("confirmed", report.confirmed());
        result.put("targetCount", report.targetCount());
        result.put("doneCount", report.doneCount());
        result.put("importantCount", report.importantCount());
        result.put("importantDone", report.importantDone());
        result.put("handoverCount", report.handoverCount());
        result.put("pointChange", report.pointChange());
        result.put("pointAfter", report.pointAfter());
        result.put("streakAfter", report.streakAfter());
        result.put("levelBefore", report.levelBefore());
        result.put("levelAfter", report.levelAfter());
        result.put("levelChange", report.levelAfter() > report.levelBefore() ? "UP"
                : report.levelAfter() < report.levelBefore() ? "DOWN" : "SAME");
        result.put("settleType", report.settleType());
        result.put("settledAt", seoulTime(report.settledAt()));
        return result;
    }

    private ObjectNode reportJson(DailyReport report) {
        ObjectNode result = summaryJson(report);
        ArrayNode items = result.putArray("items");

        for (Item item : report.items()) {
            ObjectNode node = items.addObject();
            node.put("id", Long.toString(item.id()));
            if (item.todoId() == null) {
                node.putNull("todoId");
            } else {
                node.put("todoId", Long.toString(item.todoId()));
            }
            node.put("title", item.title());
            if (item.scoreSnapshot() == null) {
                node.putNull("scoreSnapshot");
            } else {
                node.put("scoreSnapshot", item.scoreSnapshot());
            }
            node.put("important", item.important());
            node.put("addedLate", item.addedLate());
            node.put("result", item.result());
            node.put("carried", item.carried());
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

    @Override
    public void destroy() {
        if (connectionManager != null) {
            try {
                connectionManager.close();
            } catch (RuntimeException e) {
                log("성적표 API 연결 풀 종료 실패", e);
            }
        }
    }
}
