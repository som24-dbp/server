package controller.user;

import java.io.IOException;
import java.sql.SQLException;

import com.fasterxml.jackson.databind.JsonNode;

import jakarta.servlet.ServletException;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import model.domain.User;
import model.service.TeamManager.RequestError;
import model.service.UserManager;

// 회원가입(POST /api/users), 로그인·로그아웃(POST /api/auth/login, /api/auth/logout)
@WebServlet({"/api/users", "/api/auth/login", "/api/auth/logout"})
public class AuthController extends HttpServlet {
    private static final long serialVersionUID = 1L;

    private final UserManager userManager = new UserManager();

    @Override
    protected void service(HttpServletRequest request, HttpServletResponse response)
            throws ServletException, IOException {
        if (!"POST".equals(request.getMethod())) {
            UserResponse.writeError(response, 405, "METHOD_NOT_ALLOWED", "지원하지 않는 요청입니다.");
            return;
        }

        try {
            switch (request.getServletPath()) {
                case "/api/users" -> register(request, response);
                case "/api/auth/login" -> login(request, response);
                default -> logout(request, response);
            }
        } catch (RequestError e) {
            UserResponse.writeError(response, e.status, e.code, e.getMessage());
        } catch (IllegalArgumentException e) {
            UserResponse.writeError(response, 400, "VALIDATION_ERROR", e.getMessage());
        } catch (Exception e) {
            log("회원 API 처리 실패", e);
            UserResponse.writeError(response, 500, "INTERNAL_ERROR", "회원 요청을 처리하지 못했습니다.");
        }
    }

    private void register(HttpServletRequest request, HttpServletResponse response)
            throws Exception {
        JsonNode body = UserResponse.readObject(request);
        User user = userManager.register(
                UserResponse.text(body, "email"), UserResponse.text(body, "password"));

        UserResponse.writeJson(response, 201, UserResponse.userJson(user));
    }

    private void login(HttpServletRequest request, HttpServletResponse response)
            throws IOException, SQLException {
        JsonNode body = UserResponse.readObject(request);
        User user = userManager.authenticate(
                UserResponse.text(body, "email"), UserResponse.text(body, "password"));

        // 세션 고정 공격 방지를 위해 로그인 후 세션 ID 변경
        HttpSession session = request.getSession();
        request.changeSessionId();
        session.setAttribute(UserSessionUtils.USER_SESSION_KEY, user.getId());

        // 밀린 날 자동 결산 (실패해도 로그인은 유지하고 다음 로그인 때 다시 시도)
        try {
            if (userManager.settlePendingDays(user.getId()) > 0) {
                user = userManager.findById(user.getId());
            }
        } catch (SQLException | RuntimeException e) {
            log("로그인 자동 결산 실패: userId=" + user.getId(), e);
        }

        UserResponse.writeJson(response, 200, UserResponse.userJson(user));
    }

    private void logout(HttpServletRequest request, HttpServletResponse response) {
        HttpSession session = request.getSession(false);

        if (session != null) {
            session.invalidate();
        }
        response.setStatus(HttpServletResponse.SC_NO_CONTENT);
    }
}
