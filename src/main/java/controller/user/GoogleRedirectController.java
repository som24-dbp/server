package controller.user;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.Map;
import java.util.Properties;
import java.util.stream.Collectors;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import jakarta.servlet.ServletException;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import model.domain.User;
import model.service.GoogleTokenVerifier;
import model.service.UserManager;

@WebServlet({
        "/rest/user/google/start",
        "/rest/user/google/callback"
})
public class GoogleRedirectController extends HttpServlet {

    private static final long serialVersionUID = 1L;
    private static final String LOGIN_ATTEMPT = "googleRedirectLoginAttempt";
    private static final long LOGIN_TIMEOUT_MS = Duration.ofMinutes(5).toMillis();
    private static final String GOOGLE_AUTH_URL = "https://accounts.google.com/o/oauth2/v2/auth";
    private static final URI GOOGLE_TOKEN_URL = URI.create("https://oauth2.googleapis.com/token");

    private final SecureRandom random = new SecureRandom();
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final UserManager userManager = new UserManager();
    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    private String clientId;
    private String clientSecret;
    private String redirectUri;
    private URI frontendOrigin;
    private GoogleTokenVerifier tokenVerifier;

    private record LoginAttempt(String state, String nonce, String codeVerifier,
            long expiresAt) {
    }

    @Override
    public void init() throws ServletException {
        Properties config = new Properties();
        try (InputStream input = getClass().getResourceAsStream("/context.properties")) {
            if (input == null) {
                throw new ServletException("context.properties 파일을 찾을 수 없습니다.");
            }
            config.load(input);
        } catch (IOException e) {
            throw new ServletException("구글 로그인 설정을 읽지 못했습니다.", e);
        }

        clientId = requiredProperty(config, "google.client.id");
        clientSecret = requiredProperty(config, "google.client.secret");
        redirectUri = requiredProperty(config, "google.redirect.uri");
        frontendOrigin = URI.create(redirectUri).resolve("/");
        tokenVerifier = new GoogleTokenVerifier(clientId);
    }

    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response)
            throws IOException, ServletException {
        response.setHeader("Cache-Control", "no-store");
        response.setHeader("Referrer-Policy", "no-referrer");

        if ("/rest/user/google/start".equals(request.getServletPath())) {
            startLogin(request, response);
            return;
        }

        finishLogin(request, response);
    }

    private void startLogin(HttpServletRequest request, HttpServletResponse response)
            throws IOException, ServletException {
        LoginAttempt attempt = new LoginAttempt(randomToken(), randomToken(), randomToken(),
                System.currentTimeMillis() + LOGIN_TIMEOUT_MS);

        byte[] digest;
        try {
            digest = MessageDigest.getInstance("SHA-256")
                    .digest(attempt.codeVerifier().getBytes(StandardCharsets.US_ASCII));
        } catch (NoSuchAlgorithmException e) {
            throw new ServletException("구글 로그인 요청을 준비하지 못했습니다.", e);
        }

        String challenge = Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
        HttpSession session = request.getSession();
        synchronized (session) {
            session.setAttribute(LOGIN_ATTEMPT, attempt);
        }

        String query = encodeForm(Map.of(
                "client_id", clientId,
                "redirect_uri", redirectUri,
                "response_type", "code",
                "scope", "openid email profile",
                "state", attempt.state(),
                "nonce", attempt.nonce(),
                "code_challenge", challenge,
                "code_challenge_method", "S256"));
        response.sendRedirect(GOOGLE_AUTH_URL + "?" + query);
    }

    private void finishLogin(HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        HttpSession session = request.getSession(false);
        LoginAttempt attempt = consumeAttempt(session, request.getParameter("state"));
        String code = request.getParameter("code");

        if (attempt == null || code == null || code.isBlank()
                || request.getParameter("error") != null) {
            redirectToFrontend(response, "#/login?google=failed");
            return;
        }

        User user;
        try {
            JsonNode claims = tokenVerifier.verify(exchangeCode(code, attempt.codeVerifier()));
            if (!attempt.nonce().equals(claims.path("nonce").asText())) {
                redirectToFrontend(response, "#/login?google=failed");
                return;
            }

            user = userManager.loginWithGoogle(
                    claims.path("sub").asText(), claims.path("email").asText());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            redirectToFrontend(response, "#/login?google=failed");
            return;
        } catch (Exception e) {
            log("Google login failed (" + e.getClass().getSimpleName() + ")");
            redirectToFrontend(response, "#/login?google=failed");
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

        if (user.getNickname() == null || user.getCharacterType() == null) {
            redirectToFrontend(response, "#/login?google=setup-required");
            return;
        }

        redirectToFrontend(response, "#/home");
    }

    private String exchangeCode(String code, String codeVerifier)
            throws IOException, InterruptedException {
        String body = encodeForm(Map.of(
                "code", code,
                "client_id", clientId,
                "client_secret", clientSecret,
                "redirect_uri", redirectUri,
                "grant_type", "authorization_code",
                "code_verifier", codeVerifier));

        HttpRequest tokenRequest = HttpRequest.newBuilder(GOOGLE_TOKEN_URL)
                .timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();

        HttpResponse<String> tokenResponse =
                httpClient.send(tokenRequest, HttpResponse.BodyHandlers.ofString());

        if (tokenResponse.statusCode() != 200) {
            throw new IOException("Google 토큰 교환 실패: HTTP " + tokenResponse.statusCode());
        }

        JsonNode json = objectMapper.readTree(tokenResponse.body());
        String idToken = json == null ? "" : json.path("id_token").asText();
        if (idToken.isBlank()) {
            throw new IOException("Google 응답에 ID 토큰이 없습니다.");
        }
        return idToken;
    }

    private static LoginAttempt consumeAttempt(HttpSession session, String state) {
        if (session == null || state == null) {
            return null;
        }

        synchronized (session) {
            Object pending = session.getAttribute(LOGIN_ATTEMPT);
            if (!(pending instanceof LoginAttempt attempt) || !attempt.state().equals(state)) {
                return null;
            }
            session.removeAttribute(LOGIN_ATTEMPT);
            return attempt.expiresAt() > System.currentTimeMillis() ? attempt : null;
        }
    }

    private void redirectToFrontend(HttpServletResponse response, String route)
            throws IOException {
        response.sendRedirect(frontendOrigin.resolve(route).toString());
    }

    private String randomToken() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String encodeForm(Map<String, String> parameters) {
        return parameters.entrySet().stream()
                .map(entry -> URLEncoder.encode(entry.getKey(), StandardCharsets.UTF_8)
                        + "=" + URLEncoder.encode(entry.getValue(), StandardCharsets.UTF_8))
                .collect(Collectors.joining("&"));
    }

    private static String requiredProperty(Properties config, String key)
            throws ServletException {
        String value = config.getProperty(key, "").trim();
        if (value.isEmpty()) {
            throw new ServletException(key + " 설정이 필요합니다.");
        }
        return value;
    }
}