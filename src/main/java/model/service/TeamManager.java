package model.service;

import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Locale;

import model.dao.ConnectionManager;
import model.dao.TeamDAO;
import model.dto.TeamSummary;

public class TeamManager {
    private static final String CODE_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final int CODE_LENGTH = 6;
    private static final int MAX_CODE_ATTEMPTS = 5;

    private final SecureRandom random = new SecureRandom();
    private final ConnectionManager connectionManager;
    private final TeamDAO dao = new TeamDAO();

    public TeamManager(ConnectionManager connectionManager) {
        this.connectionManager = connectionManager;
    }

    public List<TeamSummary> list(long userId) throws SQLException {
        try (Connection connection = connectionManager.getConnection()) {
            return dao.findByUserId(connection, userId);
        }
    }

    public TeamSummary create(long userId, String teamName) throws SQLException {
        String name = teamName.strip();
        if (name.isEmpty() || name.codePointCount(0, name.length()) > 100) {
            throw new IllegalArgumentException("팀 이름은 1~100자로 입력해 주세요.");
        }

        for (int attempt = 0; attempt < MAX_CODE_ATTEMPTS; attempt++) {
            String inviteCode = generateInviteCode();

            try {
                return inTransaction(connection -> {
                    // 팀 생성과 팀장 회원 등록의 동일 트랜잭션 처리
                    long teamId = dao.insertTeam(connection, userId, name, inviteCode);
                    if (dao.addMember(connection, teamId, userId) != 1) {
                        throw new SQLException("팀장 회원 정보를 등록하지 못했습니다.");
                    }
                    return requireSummary(connection, userId, teamId);
                });
            } catch (SQLException e) {
                String message = e.getMessage();
                if (e.getErrorCode() != 1 || message == null
                        || !message.toUpperCase(Locale.ROOT).contains("UK_TEAM_INVITE_CODE")) {
                    throw e;
                }
                // 초대 코드 고유 제약 충돌 시 새 코드로 재시도
            }
        }

        throw new SQLException("팀 초대 코드를 발급하지 못했습니다.");
    }

    public TeamSummary join(long userId, String inputCode) throws SQLException {
        String inviteCode = inputCode.strip();
        if (!inviteCode.matches("[A-Za-z0-9]{1,10}")) {
            throw new IllegalArgumentException("초대 코드는 영문과 숫자로 입력해 주세요.");
        }
        String normalizedCode = inviteCode.toUpperCase(Locale.ROOT);

        return inTransaction(connection -> {
            Long teamId = dao.findByInviteCode(connection, normalizedCode);
            if (teamId == null) {
                throw new RequestError(404, "INVITE_CODE_NOT_FOUND", "초대 코드를 찾을 수 없습니다.");
            }

            try {
                if (dao.addMember(connection, teamId, userId) == 0) {
                    throw alreadyJoined();
                }
            } catch (SQLException e) {
                // 참여 요청이 겹칠 때 복합 기본 키로 중복 차단
                if (e.getErrorCode() == 1) {
                    throw alreadyJoined();
                }
                throw e;
            }

            return requireSummary(connection, userId, teamId);
        });
    }

    private TeamSummary requireSummary(Connection connection, long userId, long teamId)
            throws SQLException {
        TeamSummary team = dao.findForMember(connection, userId, teamId);
        if (team == null) {
            throw new SQLException("저장한 팀 정보를 읽지 못했습니다.");
        }
        return team;
    }

    private RequestError alreadyJoined() {
        return new RequestError(409, "TEAM_ALREADY_JOINED", "이미 참여한 팀입니다.");
    }

    private String generateInviteCode() {
        StringBuilder code = new StringBuilder(CODE_LENGTH);
        for (int i = 0; i < CODE_LENGTH; i++) {
            code.append(CODE_CHARS.charAt(random.nextInt(CODE_CHARS.length())));
        }
        return code.toString();
    }

    private TeamSummary inTransaction(TeamWork work) throws SQLException {
        try (Connection connection = connectionManager.getConnection()) {
            connection.setAutoCommit(false);
            try {
                TeamSummary team = work.execute(connection);
                connection.commit();
                return team;
            } catch (SQLException | RuntimeException e) {
                try {
                    connection.rollback();
                } catch (SQLException rollbackError) {
                    e.addSuppressed(rollbackError);
                }
                throw e;
            }
        }
    }

    @FunctionalInterface
    private interface TeamWork {
        TeamSummary execute(Connection connection) throws SQLException;
    }

    public static class RequestError extends RuntimeException {
        private static final long serialVersionUID = 1L;
        public final int status;
        public final String code;

        public RequestError(int status, String code, String message) {
            super(message);
            this.status = status;
            this.code = code;
        }
    }
}