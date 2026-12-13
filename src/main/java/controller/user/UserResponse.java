package controller.user;

import java.io.IOException;
import java.util.Map;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import model.domain.User;
import model.service.TeamManager.RequestError;

// 회원 API 공통 JSON 처리 (비밀번호·해시는 응답에 넣지 않음)
final class UserResponse {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private UserResponse() {
    }

    static ObjectNode userJson(User user) {
        ObjectNode result = MAPPER.createObjectNode();
        ObjectNode node = result.putObject("user");
        node.put("id", user.getId().toString());
        node.put("email", user.getEmail());
        node.put("nickname", user.getNickname());
        node.put("characterType", user.getCharacterType());
        node.put("setupDone", user.getNickname() != null && user.getCharacterType() != null);
        node.put("level", user.getCharLevel());
        node.put("growthPoint", user.getGrowthPoint());
        node.put("streakDays", user.getStreakDays());
        node.put("lastSettledDate",
                user.getLastSettledDate() == null ? null : user.getLastSettledDate().toString());
        return result;
    }

    static JsonNode readObject(HttpServletRequest request) throws IOException {
        String type = request.getContentType();

        if (type == null || !"application/json".equalsIgnoreCase(type.split(";", 2)[0].trim())) {
            throw new RequestError(415, "UNSUPPORTED_MEDIA_TYPE", "JSON 요청이 필요합니다.");
        }

        try {
            JsonNode body = MAPPER.readTree(request.getInputStream());

            if (body != null && body.isObject()) {
                return body;
            }
        } catch (JsonProcessingException e) {
            // 올바르지 않은 JSON의 입력 오류 처리
        }

        throw new IllegalArgumentException("JSON 객체를 보내 주세요.");
    }

    static String text(JsonNode body, String key) {
        JsonNode value = body.path(key);

        if (value.isMissingNode() || value.isNull()) {
            return null;
        }
        if (!value.isTextual()) {
            throw new IllegalArgumentException(key + " 값은 문자열이어야 합니다.");
        }
        return value.textValue();
    }

    static void writeError(HttpServletResponse response, int status, String code, String message)
            throws IOException {
        writeJson(response, status, Map.of("code", code, "message", message, "details", Map.of()));
    }

    static void writeJson(HttpServletResponse response, int status, Object body)
            throws IOException {
        response.setStatus(status);
        response.setHeader("Cache-Control", "no-store");
        response.setContentType("application/json;charset=UTF-8");
        MAPPER.writeValue(response.getWriter(), body);
    }
}
