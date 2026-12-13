package controller.home;

import java.io.IOException;
import java.sql.SQLException;
import java.util.Map;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import controller.user.UserSessionUtils;
import jakarta.servlet.ServletException;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import model.dao.ConnectionManager;
import model.dto.HomeSummary;
import model.service.GrowthRule;
import model.service.HomeManager;
import model.service.TeamManager.RequestError;

@WebServlet("/api/home")
public class HomeController extends HttpServlet {
    private static final long serialVersionUID = 1L;

    private final ObjectMapper mapper = new ObjectMapper();
    private ConnectionManager connectionManager;
    private HomeManager homes;

    @Override
    public void init() throws ServletException {
        try {
            connectionManager = new ConnectionManager();
            homes = new HomeManager(connectionManager);
        } catch (RuntimeException e) {
            throw new ServletException("홈 API의 DB 연결을 준비하지 못했습니다.", e);
        }
    }

    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        Long userId = UserSessionUtils.getLoginUserId(request.getSession(false));

        if (userId == null) {
            writeError(response, 401, "UNAUTHENTICATED", "로그인이 필요합니다.");
            return;
        }

        try {
            writeJson(response, 200, homeJson(homes.getHome(userId)));
        } catch (RequestError e) {
            writeError(response, e.status, e.code, e.getMessage());
        } catch (SQLException e) {
            log("홈 API DB 처리 실패", e);
            writeError(response, 500, "INTERNAL_ERROR", "홈 정보를 불러오지 못했습니다.");
        }
    }

    private ObjectNode homeJson(HomeSummary home) {
        ObjectNode result = mapper.createObjectNode();

        ObjectNode character = result.putObject("character");
        character.put("userId", Long.toString(home.userId()));
        character.put("nickname", home.nickname());
        character.put("characterType", home.characterType());
        character.put("level", home.level());
        character.put("growthPoint", home.growthPoint());
        character.put("streakDays", home.streakDays());
        character.put("levelMinPoint", GrowthRule.minPoint(home.level()));
        if (home.level() >= GrowthRule.MAX_LEVEL) {
            character.putNull("nextLevelPoint");
        } else {
            character.put("nextLevelPoint", GrowthRule.minPoint(home.level() + 1));
        }

        ObjectNode today = result.putObject("today");
        today.put("date", home.today());
        if (home.planId() == null) {
            today.putNull("planId");
        } else {
            today.put("planId", Long.toString(home.planId()));
        }
        today.put("confirmed", home.confirmed());
        today.put("rest", home.rest());
        today.put("settled", home.settled());
        today.put("targetCount", home.targetCount());
        today.put("doneCount", home.doneCount());
        today.put("handoverCount", home.handoverCount());

        result.put("pendingPassCount", home.pendingPassCount());
        return result;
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
                log("홈 API 연결 풀 종료 실패", e);
            }
        }
    }
}
