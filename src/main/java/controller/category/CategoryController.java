package controller.category;

import java.io.IOException;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import jakarta.servlet.ServletException;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

import model.dao.ConnectionManager;
import model.dto.CategoryListItem;
import model.service.CategoryManager;

@WebServlet({"/api/categories", "/api/categories/*"})
public class CategoryController extends HttpServlet {
    private static final long serialVersionUID = 1L;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private ConnectionManager connectionManager;
    private CategoryManager categoryManager;

    @Override
    public void init() throws ServletException {
        // 서버가 이 서블릿을 초기화할 때 연결 풀과 Manager를 한 번 만듦
        try {
            connectionManager = new ConnectionManager();
            categoryManager = new CategoryManager(connectionManager);
        } catch (Exception e) {
            throw new ServletException("카테고리 API의 DB 연결을 준비하지 못했습니다.", e);
        }
    }

    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        // 목록 조회는 ID가 없는 /api/categories에서 처리
        if (request.getPathInfo() != null) {
            writeError(response, 404, "NOT_FOUND", "요청한 주소를 찾을 수 없습니다.");
            return;
        }

        Long userId = requireLogin(request, response);
        if (userId == null) {
            return;
        }

        try {
            List<Map<String, String>> categories = categoryManager.list(userId)
                    .stream()
                    .map(this::toJson)
                    .toList();
            writeJson(response, 200, categories);
        } catch (SQLException e) {
            log("카테고리 목록 조회 실패", e);
            writeError(response, 500, "INTERNAL_ERROR", "목록을 불러오지 못했습니다.");
        }
    }

    @Override
    protected void doPost(HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        // 신규 등록은 ID가 없는 /api/categories에서 처리
        if (request.getPathInfo() != null) {
            writeError(response, 404, "NOT_FOUND", "요청한 주소를 찾을 수 없습니다.");
            return;
        }

        Long userId = requireLogin(request, response);
        if (userId == null) {
            return;
        }

        String name = readName(request, response);
        if (name == null) {
            return;
        }

        try {
            CategoryListItem created = categoryManager.create(userId, name);
            writeJson(response, 201, toJson(created));
        } catch (IllegalArgumentException e) {
            writeError(response, 400, "VALIDATION_ERROR", e.getMessage());
        } catch (SQLException e) {
            log("카테고리 등록 실패", e);
            writeError(response, 500, "INTERNAL_ERROR", "카테고리를 등록하지 못했습니다.");
        }
    }

    @Override
    protected void doPut(HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        Long userId = requireLogin(request, response);
        if (userId == null) {
            return;
        }

        // /api/categories/12로 요청하면 getPathInfo()는 "/12"를 반환
        Long categoryId = readCategoryId(request, response);
        if (categoryId == null) {
            return;
        }

        String name = readName(request, response);
        if (name == null) {
            return;
        }

        try {
            // 교재 UpdateUserController처럼 수정 처리는 Manager에 맡김
            CategoryListItem renamed = categoryManager.rename(userId, categoryId, name);
            if (renamed == null) {
                // 현재 회원이 수정할 수 있는 카테고리 중 해당 ID가 없움
                writeError(response, 404, "NOT_FOUND", "카테고리를 찾을 수 없습니다.");
                return;
            }

            writeJson(response, 200, toJson(renamed));
        } catch (IllegalArgumentException e) {
            writeError(response, 400, "VALIDATION_ERROR", e.getMessage());
        } catch (SQLException e) {
            log("카테고리 이름 수정 실패", e);
            writeError(response, 500, "INTERNAL_ERROR", "카테고리 이름을 수정하지 못했습니다.");
        }
    }

    private String readName(HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        // 등록과 수정 모두 같은 JSON 형식 {"name":"학교"}를 받음
        JsonNode body;
        try {
            body = objectMapper.readTree(request.getInputStream());
        } catch (JsonProcessingException e) {
            writeError(response, 400, "VALIDATION_ERROR", "JSON 형식이 올바르지 않습니다.");
            return null;
        }

        if (body == null || !body.path("name").isTextual()) {
            writeError(response, 400, "VALIDATION_ERROR", "카테고리 이름을 입력해 주세요.");
            return null;
        }

        return body.get("name").asText();
    }

    private Long requireLogin(HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        // 구글 로그인에서 세션에 저장하는 userId를 그대로 사용
        HttpSession session = request.getSession(false);
        if (session != null && session.getAttribute("userId") instanceof Long userId) {
            return userId;
        }

        writeError(response, 401, "UNAUTHENTICATED", "로그인이 필요합니다.");
        return null;
    }

    private Map<String, String> toJson(CategoryListItem category) {
        // 팀 API 명세에 맞춰 JSON의 ID를 문자열로 보냄
        return Map.of("id", category.getId().toString(), "name", category.getName());
    }

    private void writeError(HttpServletResponse response, int status, String code, String message)
            throws IOException {
        writeJson(response, status, Map.of(
                "code", code,
                "message", message,
                "details", Map.of()
        ));
    }

    private void writeJson(HttpServletResponse response, int status, Object body)
            throws IOException {
        response.setStatus(status);
        response.setContentType("application/json");
        response.setCharacterEncoding("UTF-8");
        objectMapper.writeValue(response.getWriter(), body);
    }

    @Override
    public void destroy() {
        // 서버가 서블릿을 내릴 때 이 서블릿이 만든 연결 풀을 닫음
        if (connectionManager != null) {
            try {
                connectionManager.close();
            } catch (Exception e) {
                log("카테고리 API 연결 풀 종료 실패", e);
            }
        }
    }
    
    @Override
    protected void doDelete(HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        Long userId = requireLogin(request, response);
        if (userId == null) {
            return;
        }

        Long categoryId = readCategoryId(request, response);
        if (categoryId == null) {
            return;
        }

        try {
            // 교재의 삭제 Controller처럼 실제 DB 처리는 Manager에 맡김
            CategoryManager.DeleteResult result = categoryManager.delete(userId, categoryId);

            switch (result) {
                case DELETED -> {
                    // 204 응답은 본문 없이 상태 코드만 보냄
                    response.setStatus(HttpServletResponse.SC_NO_CONTENT);
                }
                case NOT_FOUND ->
                    writeError(response, 404, "NOT_FOUND", "카테고리를 찾을 수 없습니다.");
                case IN_USE ->
                    writeError(response, 409, "CATEGORY_IN_USE",
                            "이 카테고리를 사용하는 투두가 있어 삭제할 수 없습니다.");
            }
        } catch (SQLException e) {
            log("카테고리 삭제 실패", e);
            writeError(response, 500, "INTERNAL_ERROR", "카테고리를 삭제하지 못했습니다.");
        }
    }

    private Long readCategoryId(HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        // "/12"처럼 URL 끝에 붙은 ID를 수정과 삭제에서 같은 방식으로 읽음
        String path = request.getPathInfo();
        if (path != null && path.matches("/[0-9]+")) {
            try {
                long id = Long.parseLong(path.substring(1));
                if (id > 0) {
                    return id;
                }
            } catch (NumberFormatException e) {
                // Long 범위를 넘는 숫자도 아래에서 400으로 응답
            }
        }

        writeError(response, 400, "VALIDATION_ERROR", "카테고리 ID가 올바르지 않습니다.");
        return null;
    }
}