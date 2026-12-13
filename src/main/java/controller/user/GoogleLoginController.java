package controller.user;

import java.io.IOException;
import java.util.Map;
import java.util.UUID;

import com.fasterxml.jackson.databind.ObjectMapper;

import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

import java.io.InputStream;
import java.security.GeneralSecurityException;
import java.util.Properties;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import jakarta.servlet.ServletException;
import model.domain.User;
import model.service.GoogleTokenVerifier;
import model.service.UserManager;

@WebServlet("/rest/user/google")
public class GoogleLoginController extends HttpServlet {

    private static final long serialVersionUID = 1L;
    private static final String GOOGLE_NONCE = "googleLoginNonce";
    private static final String GOOGLE_NONCE_EXPIRES_AT = "googleLoginNonceExpiresAt";
    private static final long NONCE_TTL_MILLIS = 5 * 60 * 1000L;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response)
            throws IOException {

        String nonce = UUID.randomUUID().toString();
        long expiresAt = System.currentTimeMillis() + NONCE_TTL_MILLIS;

        HttpSession session = request.getSession();
        synchronized (session) {
            session.setAttribute(GOOGLE_NONCE, nonce);
            session.setAttribute(GOOGLE_NONCE_EXPIRES_AT, expiresAt);
        }

        response.setHeader("Cache-Control", "no-store");
        response.setContentType("application/json");
        response.setCharacterEncoding("UTF-8");
        objectMapper.writeValue(response.getWriter(), Map.of("nonce", nonce));
    }
    
    private final UserManager userManager = new UserManager();
    private GoogleTokenVerifier tokenVerifier;

    @Override
    public void init() throws ServletException {
        Properties config = new Properties();

        try (InputStream input = getClass().getResourceAsStream("/context.properties")) {
            if (input == null) {
                throw new ServletException("context.properties 파일을 찾을 수 없습니다.");
            }
            config.load(input);
        } catch (IOException e) {
            throw new ServletException("로그인 설정을 읽지 못했습니다.", e);
        }

        String clientId = config.getProperty("google.client.id", "").trim();
        if (clientId.isEmpty()) {
            throw new ServletException("google.client.id가 설정되지 않았습니다.");
        }
        tokenVerifier = new GoogleTokenVerifier(clientId);
    }

    @Override
    protected void doPost(HttpServletRequest request, HttpServletResponse response)
            throws IOException {

        String contentType = request.getContentType();
        if (contentType == null
                || !"application/json".equalsIgnoreCase(contentType.split(";", 2)[0].trim())) {
            writeJson(response, 415, Map.of("message", "JSON 요청이 필요합니다."));
            return;
        }

        byte[] body = request.getInputStream().readNBytes(16_385);
        if (body.length > 16_384) {
            writeJson(response, 413, Map.of("message", "로그인 요청이 너무 큽니다."));
            return;
        }

        JsonNode json;
        try {
            json = objectMapper.readTree(body);
        } catch (JsonProcessingException e) {
            writeJson(response, 400, Map.of("message", "JSON 형식이 올바르지 않습니다."));
            return;
        }

        if (json == null || !json.path("credential").isTextual()
                || json.path("credential").asText().isBlank()) {
            writeJson(response, 400, Map.of("message", "credential이 필요합니다."));
            return;
        }

        HttpSession session = request.getSession(false);
        if (session == null) {
            writeJson(response, 401, Map.of("message", "로그인을 다시 시작해 주세요."));
            return;
        }

        JsonNode claims;
        try {
            claims = tokenVerifier.verify(json.path("credential").asText());
        } catch (IllegalArgumentException e) {
            writeJson(response, 401, Map.of("message", "구글 로그인 정보를 확인하지 못했습니다."));
            return;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            writeJson(response, 503, Map.of("message", "잠시 후 다시 로그인해 주세요."));
            return;
        } catch (IOException | GeneralSecurityException e) {
            writeJson(response, 503, Map.of("message", "잠시 후 다시 로그인해 주세요."));
            return;
        }

        if (!consumeNonce(session, claims.path("nonce").asText())) {
            writeJson(response, 401, Map.of("message", "로그인을 다시 시작해 주세요."));
            return;
        }

        User user;
        try {
            user = userManager.loginWithGoogle(
                    claims.path("sub").asText(), claims.path("email").asText());
        } catch (java.sql.SQLException e) {
            if (e.getErrorCode() == 1) {
                writeJson(response, 409, Map.of("message", "이미 등록된 이메일입니다."));
            } else {
                writeJson(response, 500, Map.of("message", "회원 정보를 처리하지 못했습니다."));
            }
            return;
        } catch (Exception e) {
            writeJson(response, 500, Map.of("message", "회원 정보를 처리하지 못했습니다."));
            return;
        }

        request.changeSessionId();
        session.setAttribute(UserSessionUtils.USER_SESSION_KEY, user.getId());

        // 밀린 날 자동 결산 (실패해도 로그인은 유지)
        try {
            userManager.settlePendingDays(user.getId());
        } catch (java.sql.SQLException | RuntimeException e) {
            log("로그인 자동 결산 실패: userId=" + user.getId(), e);
        }

        ObjectNode result = objectMapper.createObjectNode();
        ObjectNode userJson = result.putObject("user");
        userJson.put("id", user.getId().toString());
        userJson.put("email", user.getEmail());
        userJson.put("nickname", user.getNickname());
        userJson.put("characterType", user.getCharacterType());
        userJson.put("setupDone",
                user.getNickname() != null && user.getCharacterType() != null);
        writeJson(response, 200, result);
    }

    private boolean consumeNonce(HttpSession session, String tokenNonce) {
        synchronized (session) {
            Object nonce = session.getAttribute(GOOGLE_NONCE);
            Object expiresAt = session.getAttribute(GOOGLE_NONCE_EXPIRES_AT);

            if (!(nonce instanceof String expected)
                    || !(expiresAt instanceof Long expiry)
                    || expiry <= System.currentTimeMillis()
                    || !expected.equals(tokenNonce)) {
                return false;
            }

            session.removeAttribute(GOOGLE_NONCE);
            session.removeAttribute(GOOGLE_NONCE_EXPIRES_AT);
            return true;
        }
    }

    private void writeJson(HttpServletResponse response, int status, Object body)
            throws IOException {
        response.setStatus(status);
        response.setHeader("Cache-Control", "no-store");
        response.setContentType("application/json");
        response.setCharacterEncoding("UTF-8");
        objectMapper.writeValue(response.getWriter(), body);
    }
}