package controller.user;

import java.io.IOException;

import com.fasterxml.jackson.databind.JsonNode;

import jakarta.servlet.ServletException;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import model.domain.User;
import model.service.TeamManager.RequestError;
import model.service.UserManager;

// 내 정보 조회(GET /api/users/me), 첫 설정(PUT /api/users/me/setup)
@WebServlet("/api/users/*")
public class UserController extends HttpServlet {
    private static final long serialVersionUID = 1L;

    private final UserManager userManager = new UserManager();

    @Override
    protected void service(HttpServletRequest request, HttpServletResponse response)
            throws ServletException, IOException {
        Long userId = UserSessionUtils.getLoginUserId(request.getSession(false));

        if (userId == null) {
            UserResponse.writeError(response, 401, "UNAUTHENTICATED", "로그인이 필요합니다.");
            return;
        }

        String route = request.getMethod() + " " + request.getPathInfo();

        try {
            User user = switch (route) {
                case "GET /me", "HEAD /me" -> userManager.findById(userId);
                case "PUT /me/setup" -> {
                    JsonNode body = UserResponse.readObject(request);
                    yield userManager.setup(userId, UserResponse.text(body, "nickname"),
                            UserResponse.text(body, "characterType"));
                }
                default -> throw new RequestError(404, "NOT_FOUND", "요청한 주소를 찾을 수 없습니다.");
            };

            UserResponse.writeJson(response, 200, UserResponse.userJson(user));
        } catch (RequestError e) {
            UserResponse.writeError(response, e.status, e.code, e.getMessage());
        } catch (IllegalArgumentException e) {
            UserResponse.writeError(response, 400, "VALIDATION_ERROR", e.getMessage());
        } catch (Exception e) {
            log("회원 정보 API 처리 실패", e);
            UserResponse.writeError(response, 500, "INTERNAL_ERROR", "회원 요청을 처리하지 못했습니다.");
        }
    }
}
