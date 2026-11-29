package controller.team;

import java.io.IOException;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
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
import model.dto.TeamDetail;
import model.dto.TeamDetail.Member;
import model.dto.TeamDetail.Task;
import model.dto.TeamDetail.TaskInput;
import model.dto.TeamSummary;
import model.service.TeamManager;
import model.service.TeamManager.RequestError;
import model.service.TeamTaskManager;

@WebServlet({"/api/teams", "/api/teams/*"})
public class TeamController extends HttpServlet {
    private static final long serialVersionUID = 1L;
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    private static final Pattern TEAM_PATH = Pattern.compile("/([0-9]+)");
    private static final Pattern TASKS_PATH = Pattern.compile("/([0-9]+)/tasks");
    private static final Pattern TASK_PATH = Pattern.compile("/([0-9]+)/tasks/([0-9]+)");
    private static final Pattern STATUS_PATH =
            Pattern.compile("/([0-9]+)/tasks/([0-9]+)/status");

    private final ObjectMapper mapper = new ObjectMapper();
    private ConnectionManager connectionManager;
    private TeamManager teams;
    private TeamTaskManager tasks;

    @Override
    public void init() throws ServletException {
        try {
            connectionManager = new ConnectionManager();
            teams = new TeamManager(connectionManager);
            tasks = new TeamTaskManager(connectionManager);
        } catch (RuntimeException e) {
            throw new ServletException("팀 API의 DB 연결을 준비하지 못했습니다.", e);
        }
    }

    @Override
    protected void service(HttpServletRequest request, HttpServletResponse response)
            throws ServletException, IOException {
        // Servlet API 6.0에서 PATCH 요청의 명시적 연결
        switch (request.getMethod()) {
            case "GET", "HEAD", "POST", "PUT", "PATCH", "DELETE" -> handle(request, response);
            default -> super.service(request, response);
        }
    }

    private void handle(HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        // 로그인 세션에서 요청 회원 ID 조회
        Long userId = UserSessionUtils.getLoginUserId(request.getSession(false));

        if (userId == null) {
            writeError(response, 401, "UNAUTHENTICATED", "로그인이 필요합니다.");
            return;
        }

        String path = request.getPathInfo();

        try {
            switch (request.getMethod()) {
                case "GET", "HEAD" -> get(response, userId, path);
                case "POST" -> post(request, response, userId, path);
                case "PUT" -> {
                    Matcher route = match(TASK_PATH, path);
                    long teamId = positiveId(route.group(1));
                    long todoId = positiveId(route.group(2));

                    Task updated = tasks.save(userId, teamId, todoId, readTaskInput(request));
                    writeJson(response, 200, taskJson(updated, teamId));
                }
                case "PATCH" -> {
                    Matcher route = match(STATUS_PATH, path);
                    long teamId = positiveId(route.group(1));
                    long todoId = positiveId(route.group(2));
                    String status = text(readObject(request), "status");

                    Task updated = tasks.changeStatus(userId, teamId, todoId, status);
                    writeJson(response, 200, taskJson(updated, teamId));
                }
                case "DELETE" -> {
                    Matcher route = match(TASK_PATH, path);
                    tasks.delete(userId, positiveId(route.group(1)), positiveId(route.group(2)));
                    response.setStatus(HttpServletResponse.SC_NO_CONTENT);
                }
                default -> throw new RequestError(
                        405, "METHOD_NOT_ALLOWED", "지원하지 않는 요청입니다.");
            }
        } catch (RequestError e) {
            writeError(response, e.status, e.code, e.getMessage());
        } catch (IllegalArgumentException e) {
            writeError(response, 400, "VALIDATION_ERROR", e.getMessage());
        } catch (SQLException e) {
            log("팀 API DB 처리 실패", e);
            writeError(response, 500, "INTERNAL_ERROR", "팀 요청을 처리하지 못했습니다.");
        }
    }

    private void get(HttpServletResponse response, long userId, String path)
            throws IOException, SQLException {
        if (path == null) {
            writeJson(response, 200, teams.list(userId).stream().map(this::teamJson).toList());
            return;
        }

        long teamId = positiveId(match(TEAM_PATH, path).group(1));
        writeJson(response, 200, detailJson(tasks.detail(userId, teamId)));
    }

    private void post(HttpServletRequest request, HttpServletResponse response,
                      long userId, String path) throws IOException, SQLException {
        if (path == null) {
            writeJson(response, 201, teamJson(
                    teams.create(userId, requiredText(readObject(request), "teamName"))));
            return;
        }

        if ("/join".equals(path)) {
            writeJson(response, 200, teamJson(
                    teams.join(userId, requiredText(readObject(request), "inviteCode"))));
            return;
        }

        long teamId = positiveId(match(TASKS_PATH, path).group(1));
        Task created = tasks.save(userId, teamId, null, readTaskInput(request));
        writeJson(response, 201, taskJson(created, teamId));
    }

    private Matcher match(Pattern pattern, String path) {
        Matcher matcher = pattern.matcher(path == null ? "" : path);

        if (!matcher.matches()) {
            throw new RequestError(404, "NOT_FOUND", "요청한 주소를 찾을 수 없습니다.");
        }

        return matcher;
    }

    private long positiveId(String value) {
        if (value != null && value.matches("[0-9]+")) {
            try {
                long id = Long.parseLong(value);
                if (id > 0) {
                    return id;
                }
            } catch (NumberFormatException e) {
                // Long 범위를 벗어난 ID의 입력 오류 처리
            }
        }

        throw new IllegalArgumentException("ID는 양의 정수여야 합니다.");
    }

    private TaskInput readTaskInput(HttpServletRequest request) throws IOException {
        JsonNode body = readObject(request);
        JsonNode assignee = body.path("assigneeId");

        if (!assignee.isTextual() && !assignee.isIntegralNumber()) {
            throw new IllegalArgumentException("담당자 ID를 입력해 주세요.");
        }

        JsonNode importance = body.path("importance");
        Integer importanceValue = null;

        if (!importance.isMissingNode() && !importance.isNull()) {
            if (!importance.isIntegralNumber() || !importance.canConvertToInt()) {
                throw new IllegalArgumentException("중요도는 1~5 사이의 정수여야 합니다.");
            }
            importanceValue = importance.intValue();
        }

        return new TaskInput(
                requiredText(body, "title"),
                text(body, "description"),
                importanceValue,
                readDate(text(body, "dueDate")),
                positiveId(assignee.asText())
        );
    }

    private LocalDate readDate(String value) {
        if (value == null) {
            return null;
        }

        if (value.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")) {
            try {
                LocalDate date = LocalDate.parse(value);
                if (date.getYear() > 0) {
                    return date;
                }
            } catch (DateTimeParseException e) {
                // 유효하지 않은 날짜의 입력 오류 처리
            }
        }

        throw new IllegalArgumentException("마감일은 YYYY-MM-DD 형식이어야 합니다.");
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

    private String requiredText(JsonNode body, String key) {
        String value = text(body, key);

        if (value == null) {
            throw new IllegalArgumentException(key + " 값을 입력해 주세요.");
        }

        return value;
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

    private ObjectNode detailJson(TeamDetail detail) {
        // 기존 팀 응답에 팀원과 팀 작업 목록 추가
        ObjectNode result = teamJson(detail.team());
        ArrayNode members = result.putArray("members");

        for (Member member : detail.members()) {
            ObjectNode item = members.addObject();
            item.put("userId", Long.toString(member.userId()));
            item.put("nickname", member.nickname());
            item.put("characterType", member.characterType());
            item.put("joinedAt", seoulTime(member.joinedAt()));
        }

        ArrayNode work = result.putArray("tasks");

        for (Task task : detail.tasks()) {
            work.add(taskJson(task, detail.team().id()));
        }

        return result;
    }

    private ObjectNode teamJson(TeamSummary team) {
        ObjectNode result = mapper.createObjectNode();
        result.put("id", Long.toString(team.id()));
        result.put("name", team.name());
        result.put("inviteCode", team.inviteCode());
        result.put("createdAt", seoulTime(team.createdAt()));
        result.put("myRole", team.myRole());
        result.put("memberCount", team.memberCount());
        result.put("taskCount", team.taskCount());
        result.put("completedTaskCount", team.completedTaskCount());

        ObjectNode leader = result.putObject("leader");
        leader.put("id", Long.toString(team.leaderId()));
        leader.put("nickname", team.leaderNickname());

        return result;
    }

    private ObjectNode taskJson(Task task, long teamId) {
        // 개인 투두와 공통인 Todo 응답 형식
        ObjectNode result = mapper.createObjectNode();
        result.put("id", Long.toString(task.id()));
        result.put("title", task.title());
        result.put("description", task.description());
        result.put("importance", task.importance());
        result.put("dueDate", task.dueDate());
        result.put("status", task.status());
        result.put("createdAt", seoulTime(task.createdAt()));
        result.put("completedAt", seoulTime(task.completedAt()));
        result.put("priorityScore", task.priorityScore());
        result.put("important", task.priorityScore() >= 55);
        result.put("inTodayPlan", task.inTodayPlan());
        result.putNull("category");

        ObjectNode owner = result.putObject("owner");
        owner.put("id", Long.toString(task.ownerId()));
        owner.put("nickname", task.ownerNickname());

        ObjectNode team = result.putObject("team");
        team.put("id", Long.toString(teamId));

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
        // 서블릿 종료 시 연결 풀 정리
        if (connectionManager != null) {
            try {
                connectionManager.close();
            } catch (RuntimeException e) {
                log("팀 API 연결 풀 종료 실패", e);
            }
        }
    }
}