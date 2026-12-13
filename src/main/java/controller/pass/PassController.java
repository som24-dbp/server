package controller.pass;

import java.io.IOException;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.ZoneId;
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
import model.domain.TaskPass;
import model.service.PassManager;
import model.service.TeamManager.RequestError;

@WebServlet({"/api/passes", "/api/passes/*"})
public class PassController extends HttpServlet {
    private static final long serialVersionUID = 1L;
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    private static final Pattern PASS_PATH = Pattern.compile("/([0-9]{1,18})");
    private static final Pattern ANSWER_PATH = Pattern.compile("/([0-9]{1,18})/(accept|reject)");

    private final ObjectMapper mapper = new ObjectMapper();
    private ConnectionManager connectionManager;
    private PassManager passes;

    @Override
    public void init() throws ServletException {
        try {
            connectionManager = new ConnectionManager();
            passes = new PassManager(connectionManager);
        } catch (RuntimeException e) {
            throw new ServletException("패스 API의 DB 연결을 준비하지 못했습니다.", e);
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

        String path = request.getPathInfo();
        String method = request.getMethod();

        try {
            if (path == null && ("GET".equals(method) || "HEAD".equals(method))) {
                ArrayNode list = mapper.createArrayNode();
                for (TaskPass pass : passes.list(userId, request.getParameter("box"))) {
                    list.add(passJson(pass, userId));
                }
                writeJson(response, 200, list);
            } else if (path == null && "POST".equals(method)) {
                JsonNode body = readObject(request);
                TaskPass created = passes.request(userId, positiveId(body.path("todoId")),
                        positiveId(body.path("toUserId")), text(body, "message"));
                writeJson(response, 201, passJson(created, userId));
            } else if ("GET".equals(method) || "HEAD".equals(method)) {
                long passId = positiveId(match(PASS_PATH, path).group(1));
                writeJson(response, 200, passJson(passes.get(userId, passId), userId));
            } else if ("POST".equals(method)) {
                Matcher route = match(ANSWER_PATH, path);
                long passId = positiveId(route.group(1));
                TaskPass answered = "accept".equals(route.group(2))
                        ? passes.accept(userId, passId)
                        : passes.reject(userId, passId);
                writeJson(response, 200, passJson(answered, userId));
            } else {
                throw new RequestError(405, "METHOD_NOT_ALLOWED", "지원하지 않는 요청입니다.");
            }
        } catch (RequestError e) {
            writeError(response, e.status, e.code, e.getMessage());
        } catch (IllegalArgumentException e) {
            writeError(response, 400, "VALIDATION_ERROR", e.getMessage());
        } catch (SQLException e) {
            log("패스 API DB 처리 실패", e);
            writeError(response, 500, "INTERNAL_ERROR", "패스 요청을 처리하지 못했습니다.");
        }
    }

    private Matcher match(Pattern pattern, String path) {
        Matcher matcher = pattern.matcher(path == null ? "" : path);

        if (!matcher.matches()) {
            throw new RequestError(404, "NOT_FOUND", "요청한 주소를 찾을 수 없습니다.");
        }

        return matcher;
    }

    private long positiveId(String value) {
        if (value != null && value.matches("[0-9]{1,18}")) {
            long id = Long.parseLong(value);
            if (id > 0) {
                return id;
            }
        }

        throw new IllegalArgumentException("ID는 양의 정수여야 합니다.");
    }

    private long positiveId(JsonNode value) {
        if (!value.isTextual() && !value.isIntegralNumber()) {
            throw new IllegalArgumentException("ID는 양의 정수여야 합니다.");
        }
        return positiveId(value.asText());
    }

    private String text(JsonNode body, String key) {
        JsonNode value = body.path(key);

        if (value.isMissingNode() || value.isNull()) {
            return null;
        }
        if (!value.isTextual()) {
            throw new IllegalArgumentException(key + " 값은 문자열이어야 합니다.");
        }
        return value.textValue();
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

    private ObjectNode passJson(TaskPass pass, long viewerId) {
        ObjectNode result = mapper.createObjectNode();
        result.put("id", Long.toString(pass.id()));
        result.put("status", pass.status());
        result.put("message", pass.message());
        result.put("requestedAt", seoulTime(pass.requestedAt()));
        result.put("respondedAt", seoulTime(pass.respondedAt()));
        result.put("direction", pass.toUserId() == viewerId ? "RECEIVED" : "SENT");

        ObjectNode todo = result.putObject("todo");
        todo.put("id", Long.toString(pass.todoId()));
        todo.put("title", pass.todoTitle());
        todo.put("status", pass.todoStatus());

        if (pass.teamId() == null) {
            result.putNull("team");
        } else {
            ObjectNode team = result.putObject("team");
            team.put("id", Long.toString(pass.teamId()));
            team.put("name", pass.teamName());
        }

        ObjectNode from = result.putObject("from");
        from.put("id", Long.toString(pass.fromUserId()));
        from.put("nickname", pass.fromNickname());

        ObjectNode to = result.putObject("to");
        to.put("id", Long.toString(pass.toUserId()));
        to.put("nickname", pass.toNickname());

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
                log("패스 API 연결 풀 종료 실패", e);
            }
        }
    }
}
