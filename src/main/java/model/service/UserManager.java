package model.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.SQLException;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Set;

import model.dao.ConnectionManager;
import model.dao.UserDAO;
import model.domain.User;
import model.service.TeamManager.RequestError;

public class UserManager {

    private static final int ORACLE_UNIQUE_CONSTRAINT_VIOLATION = 1;
    private static final Set<String> CHARACTER_TYPES =
            Set.of("springSom", "summerSom", "autumnSom", "winterSom");

    private final UserDAO userDAO = new UserDAO();

    // 로그인 직후 자동 결산용 (처음 사용할 때 연결 풀 생성)
    private static SettlementManager settlementManager;

    private static synchronized SettlementManager settlementManager() {
        if (settlementManager == null) {
            settlementManager = new SettlementManager(new ConnectionManager());
        }
        return settlementManager;
    }

    public User register(String email, String password) throws Exception {
        String normalizedEmail = normalizeEmail(email);
        validatePassword(password);

        if (userDAO.findUserByEmail(normalizedEmail) != null) {
            throw duplicateEmail();
        }

        try {
            userDAO.insert(normalizedEmail, hash(password));
        } catch (SQLException e) {
            // 가입 요청이 겹칠 때 이메일 고유 제약으로 중복 차단
            if (e.getErrorCode() == ORACLE_UNIQUE_CONSTRAINT_VIOLATION) {
                throw duplicateEmail();
            }
            throw e;
        }

        User created = userDAO.findUserByEmail(normalizedEmail);
        if (created == null) {
            throw new SQLException("가입한 회원을 다시 조회하지 못했습니다.");
        }
        return created;
    }

    public User authenticate(String email, String password) throws SQLException {
        if (email == null || password == null || email.isBlank() || password.isEmpty()) {
            throw new IllegalArgumentException("이메일과 비밀번호를 입력해 주세요.");
        }

        String normalizedEmail = email.strip();
        String storedHash = userDAO.findPasswordHash(normalizedEmail);

        // 구글로만 가입한 회원은 비밀번호가 없어서 이메일 로그인 불가
        if (storedHash == null || !MessageDigest.isEqual(
                storedHash.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.US_ASCII),
                hash(password).getBytes(StandardCharsets.US_ASCII))) {
            throw new RequestError(401, "INVALID_CREDENTIALS", "이메일 또는 비밀번호가 올바르지 않습니다.");
        }

        return userDAO.findUserByEmail(normalizedEmail);
    }

    public User findById(long userId) throws SQLException {
        User user = userDAO.findUserById(userId);

        if (user == null) {
            throw new RequestError(404, "USER_NOT_FOUND", "회원을 찾을 수 없습니다.");
        }
        return user;
    }

    public User setup(long userId, String nickname, String characterType) throws Exception {
        String name = nickname == null ? "" : nickname.strip();

        if (name.isEmpty() || name.codePointCount(0, name.length()) > 20) {
            throw new IllegalArgumentException("닉네임은 1~20자로 입력해 주세요.");
        }
        if (characterType == null || !CHARACTER_TYPES.contains(characterType)) {
            throw new IllegalArgumentException("캐릭터를 선택해 주세요.");
        }
        if (userDAO.updateSetup(userId, name, characterType) != 1) {
            throw new RequestError(404, "USER_NOT_FOUND", "회원을 찾을 수 없습니다.");
        }

        return findById(userId);
    }

    // 로그인할 때 결산하지 않은 지난날을 자동 결산
    public int settlePendingDays(long userId) throws SQLException {
        return settlementManager().settlePending(userId);
    }

    private String normalizeEmail(String email) {
        String value = email == null ? "" : email.strip();

        if (value.length() > 255 || !value.matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+")) {
            throw new IllegalArgumentException("이메일 형식이 올바르지 않습니다.");
        }
        return value;
    }

    private void validatePassword(String password) {
        if (password == null || password.length() < 8 || password.length() > 64) {
            throw new IllegalArgumentException("비밀번호는 8~64자로 입력해 주세요.");
        }
    }

    // 비밀번호는 SHA-256 해시값(소문자 16진수)으로 저장
    static String hash(String password) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(password.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256을 사용할 수 없습니다.", e);
        }
    }

    private RequestError duplicateEmail() {
        return new RequestError(409, "EMAIL_DUPLICATED", "이미 가입한 이메일입니다.");
    }

    public User loginWithGoogle(String googleSub, String email) throws Exception {
        User existingUser = userDAO.findUserByGoogleSub(googleSub);
        if (existingUser != null) {
            return existingUser;
        }

        try {
            userDAO.createGoogleUser(googleSub, email);
        } catch (SQLException e) {
            if (e.getErrorCode() == ORACLE_UNIQUE_CONSTRAINT_VIOLATION) {
                User registeredUser = userDAO.findUserByGoogleSub(googleSub);
                if (registeredUser != null) {
                    return registeredUser;
                }
            }
            throw e;
        }

        User createdUser = userDAO.findUserByGoogleSub(googleSub);
        if (createdUser == null) {
            throw new SQLException("등록한 구글 회원을 다시 조회하지 못했습니다.");
        }
        return createdUser;
    }
}