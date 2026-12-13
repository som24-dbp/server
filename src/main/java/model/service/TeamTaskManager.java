package model.service;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Set;

import model.dao.ConnectionManager;
import model.dao.TeamDAO;
import model.dao.TeamTaskDAO;
import model.dto.TeamDetail;
import model.dto.TeamDetail.Task;
import model.dto.TeamDetail.TaskInput;
import model.dto.TeamSummary;
import model.service.TeamManager.RequestError;

public class TeamTaskManager {
    private static final Set<String> STATUSES =
            Set.of("PLANNED", "IN_PROGRESS", "COMPLETED");

    private final ConnectionManager connectionManager;
    private final TeamDAO teamDAO = new TeamDAO();
    private final TeamTaskDAO taskDAO = new TeamTaskDAO();

    public TeamTaskManager(ConnectionManager connectionManager) {
        this.connectionManager = connectionManager;
    }

    public TeamDetail detail(long userId, long teamId) throws SQLException {
        try (Connection conn = connectionManager.getConnection()) {
            TeamSummary team = requireTeamMember(conn, userId, teamId);

            return new TeamDetail(
                    team,
                    taskDAO.findMembers(conn, teamId),
                    taskDAO.findTasks(conn, userId, teamId)
            );
        }
    }

    public Task save(long userId, long teamId, Long todoId, TaskInput input)
            throws SQLException {
        TaskInput validated = validate(input);

        return inTransaction(conn -> {
            requireLeader(conn, userId, teamId);
            Long oldOwner = todoId == null ? null : requireTaskOwner(conn, teamId, todoId);

            if (!taskDAO.lockMember(conn, teamId, validated.assigneeId())) {
                throw new RequestError(
                        400, "INVALID_ASSIGNEE", "같은 팀의 회원을 선택해 주세요.");
            }

            if (todoId == null) {
                long createdId = taskDAO.insert(conn, teamId, validated);
                return readSavedTask(conn, userId, teamId, createdId);
            }

            taskDAO.update(conn, teamId, todoId, validated);

            // 담당자 변경과 같은 트랜잭션에서 대기 중인 패스 종료,
            // 이전 담당자의 결산 전 계획 항목은 인계 처리 (평가 대상 제외)
            if (oldOwner != validated.assigneeId()) {
                taskDAO.closePendingPasses(conn, todoId);
                taskDAO.handOverPlanItems(conn, todoId, oldOwner);
            }

            return readSavedTask(conn, userId, teamId, todoId);
        });
    }

    public Task changeStatus(long userId, long teamId, long todoId, String status)
            throws SQLException {
        if (status == null || !STATUSES.contains(status)) {
            throw new IllegalArgumentException("작업 상태가 올바르지 않습니다.");
        }

        return inTransaction(conn -> {
            requireTeamMember(conn, userId, teamId);

            if (requireTaskOwner(conn, teamId, todoId) != userId) {
                throw new RequestError(
                        403, "FORBIDDEN", "담당자만 상태를 변경할 수 있습니다.");
            }

            taskDAO.changeStatus(conn, teamId, todoId, status);

            if ("COMPLETED".equals(status)) {
                taskDAO.closePendingPasses(conn, todoId);
            }

            return readSavedTask(conn, userId, teamId, todoId);
        });
    }

    public void delete(long userId, long teamId, long todoId) throws SQLException {
        inTransaction(conn -> {
            requireLeader(conn, userId, teamId);
            requireTaskOwner(conn, teamId, todoId);
            taskDAO.delete(conn, teamId, todoId);
            return null;
        });
    }

    private TeamSummary requireTeamMember(Connection conn, long userId, long teamId)
            throws SQLException {
        TeamSummary team = teamDAO.findForMember(conn, userId, teamId);
        if (team != null) {
            return team;
        }

        if (!taskDAO.teamExists(conn, teamId)) {
            throw new RequestError(404, "NOT_FOUND", "팀을 찾을 수 없습니다.");
        }

        throw new RequestError(403, "FORBIDDEN", "팀원만 팀 정보를 볼 수 있습니다.");
    }

    private void requireLeader(Connection conn, long userId, long teamId)
            throws SQLException {
        if (requireTeamMember(conn, userId, teamId).leaderId() != userId) {
            throw new RequestError(403, "FORBIDDEN", "팀장만 작업을 관리할 수 있습니다.");
        }
    }

    private long requireTaskOwner(Connection conn, long teamId, long todoId)
            throws SQLException {
        Long ownerId = taskDAO.lockTaskOwner(conn, teamId, todoId);

        if (ownerId == null) {
            throw new RequestError(404, "NOT_FOUND", "해당 팀의 작업을 찾을 수 없습니다.");
        }

        return ownerId;
    }

    private Task readSavedTask(Connection conn, long userId, long teamId, long todoId)
            throws SQLException {
        Task task = taskDAO.findTask(conn, userId, teamId, todoId);

        if (task == null) {
            throw new SQLException("저장한 작업을 읽지 못했습니다.");
        }

        return task;
    }

    private TaskInput validate(TaskInput input) {
        // 개인 투두와 같은 제목·설명·중요도 입력 기준
        String title = input.title() == null ? "" : input.title().strip();

        if (title.isEmpty() || title.codePointCount(0, title.length()) > 200) {
            throw new IllegalArgumentException("제목은 1~200자로 입력해 주세요.");
        }

        String description = input.description();
        if (description != null && description.codePointCount(0, description.length()) > 2000) {
            throw new IllegalArgumentException("설명은 2,000자 이하여야 합니다.");
        }

        int importance = input.importance() == null ? 3 : input.importance();
        if (importance < 1 || importance > 5) {
            throw new IllegalArgumentException("중요도는 1~5 사이여야 합니다.");
        }

        return new TaskInput(title, description, importance, input.dueDate(), input.assigneeId());
    }

    private <T> T inTransaction(TaskWork<T> work) throws SQLException {
        // JDBC 교재의 작업 단위 커밋과 오류 시 롤백
        try (Connection conn = connectionManager.getConnection()) {
            conn.setAutoCommit(false);

            try {
                T result = work.execute(conn);
                conn.commit();
                return result;
            } catch (SQLException | RuntimeException e) {
                try {
                    conn.rollback();
                } catch (SQLException rollbackError) {
                    e.addSuppressed(rollbackError);
                }

                throw e;
            }
        }
    }

    @FunctionalInterface
    private interface TaskWork<T> {
        T execute(Connection conn) throws SQLException;
    }
}