package model.service;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;

import model.dao.ConnectionManager;
import model.dao.TaskPassDAO;
import model.dao.TaskPassDAO.PassRow;
import model.dao.TaskPassDAO.TodoState;
import model.domain.TaskPass;
import model.service.TeamManager.RequestError;

public class PassManager {
    private static final int MAX_MESSAGE_LENGTH = 500;

    private final ConnectionManager connectionManager;
    private final TaskPassDAO dao = new TaskPassDAO();

    public PassManager(ConnectionManager connectionManager) {
        this.connectionManager = connectionManager;
    }

    // 패스 요청: 내가 담당하는 미완료 팀 작업을 같은 팀원에게
    public TaskPass request(long userId, long todoId, long toUserId, String message)
            throws SQLException {
        String text = message == null ? null : message.strip();
        if (text != null && text.isEmpty()) {
            text = null;
        }
        if (text != null && text.codePointCount(0, text.length()) > MAX_MESSAGE_LENGTH) {
            throw new IllegalArgumentException("메시지는 500자 이하여야 합니다.");
        }
        if (toUserId == userId) {
            throw new IllegalArgumentException("자기 자신에게는 패스할 수 없습니다.");
        }

        String validMessage = text;

        return inTransaction(conn -> {
            // 담당자인지 잠금 없이 먼저 확인해서, 권한 없는 요청이 남의 작업을 잠그지 않게 함
            requireOwner(dao.findTodo(conn, todoId), userId);

            // 확인 후 잠그고 다시 검사 (그 사이 담당자가 바뀌었을 수 있음)
            TodoState todo = dao.lockTodo(conn, todoId);
            requireOwner(todo, userId);

            if (todo.teamId() == null) {
                throw new RequestError(400, "NOT_TEAM_TASK", "팀 작업만 패스할 수 있습니다.");
            }
            if ("COMPLETED".equals(todo.status())) {
                throw new RequestError(409, "TODO_COMPLETED", "완료된 작업은 패스할 수 없습니다.");
            }
            if (!dao.isTeamMember(conn, todo.teamId(), toUserId)) {
                throw new RequestError(400, "INVALID_RECEIVER", "같은 팀원에게만 패스할 수 있습니다.");
            }
            if (dao.existsPending(conn, todoId)) {
                throw new RequestError(409, "PASS_PENDING", "이미 대기 중인 패스 요청이 있습니다.");
            }

            long passId = dao.create(conn, todoId, userId, toUserId, validMessage);
            return dao.findById(conn, passId);
        });
    }

    private void requireOwner(TodoState todo, long userId) {
        if (todo == null) {
            throw new RequestError(404, "NOT_FOUND", "작업을 찾을 수 없습니다.");
        }
        if (todo.ownerId() != userId) {
            throw new RequestError(403, "FORBIDDEN", "내가 담당하는 작업만 패스할 수 있습니다.");
        }
    }

    public List<TaskPass> list(long userId, String box) throws SQLException {
        boolean received;

        if (box == null || "received".equals(box)) {
            received = true;
        } else if ("sent".equals(box)) {
            received = false;
        } else {
            throw new IllegalArgumentException("box는 received 또는 sent여야 합니다.");
        }

        try (Connection conn = connectionManager.getConnection()) {
            return dao.findList(conn, userId, received);
        }
    }

    public TaskPass get(long userId, long passId) throws SQLException {
        try (Connection conn = connectionManager.getConnection()) {
            TaskPass pass = dao.findById(conn, passId);

            if (pass == null) {
                throw new RequestError(404, "NOT_FOUND", "패스 요청을 찾을 수 없습니다.");
            }
            if (pass.fromUserId() != userId && pass.toUserId() != userId) {
                throw new RequestError(403, "FORBIDDEN", "내가 보내거나 받은 요청만 볼 수 있습니다.");
            }

            return pass;
        }
    }

    // 수락: TODO 담당자 변경 + 요청 ACCEPTED + 요청자의 계획 항목 HANDED_OVER를 한 트랜잭션으로
    public TaskPass accept(long userId, long passId) throws SQLException {
        Answer answer = inTransaction(conn -> {
            PassRow pass = lockPending(conn, userId, passId);
            String invalid = invalidReason(conn, pass);

            if (invalid != null) {
                // 응답 전 검사에 실패한 요청은 종료 처리 후 409
                dao.respond(conn, passId, "CLOSED");
                return new Answer(null, invalid);
            }

            if (dao.respond(conn, passId, "ACCEPTED") != 1) {
                throw alreadyAnswered();
            }
            dao.changeOwner(conn, pass.todoId(), pass.fromUserId(), pass.toUserId());
            dao.handOverPlanItems(conn, pass.todoId(), pass.fromUserId());

            return new Answer(dao.findById(conn, passId), null);
        });

        if (answer.invalidReason() != null) {
            throw new RequestError(409, "PASS_INVALID", answer.invalidReason());
        }
        return answer.pass();
    }

    public TaskPass reject(long userId, long passId) throws SQLException {
        return inTransaction(conn -> {
            lockPending(conn, userId, passId);

            if (dao.respond(conn, passId, "REJECTED") != 1) {
                throw alreadyAnswered();
            }
            return dao.findById(conn, passId);
        });
    }

    private PassRow lockPending(Connection conn, long userId, long passId) throws SQLException {
        // 받은 사람인지 잠금 없이 먼저 확인해서, 권한 없는 요청이 남의 작업을 잠그지 않게 함
        PassRow peek = requireRecipient(dao.find(conn, passId), userId);

        // 팀 작업 수정과 같은 순서(TODO → TASK_PASS)로 잠가서 교착 방지
        dao.lockTodo(conn, peek.todoId());
        PassRow pass = requireRecipient(dao.lock(conn, passId), userId);

        if (!"PENDING".equals(pass.status())) {
            throw alreadyAnswered();
        }

        return pass;
    }

    private PassRow requireRecipient(PassRow pass, long userId) {
        if (pass == null) {
            throw new RequestError(404, "NOT_FOUND", "패스 요청을 찾을 수 없습니다.");
        }
        if (pass.toUserId() != userId) {
            throw new RequestError(403, "FORBIDDEN", "요청을 받은 사람만 응답할 수 있습니다.");
        }
        return pass;
    }

    // 응답 전 검사 4가지
    private String invalidReason(Connection conn, PassRow pass) throws SQLException {
        TodoState todo = dao.lockTodo(conn, pass.todoId());

        if (todo == null) {
            return "작업이 삭제되었습니다.";
        }
        if (todo.ownerId() != pass.fromUserId()) {
            return "요청한 사람이 더 이상 이 작업의 담당자가 아닙니다.";
        }
        if ("COMPLETED".equals(todo.status())) {
            return "이미 완료된 작업입니다.";
        }
        if (todo.teamId() == null || !dao.isTeamMember(conn, todo.teamId(), pass.toUserId())) {
            return "더 이상 이 팀의 팀원이 아닙니다.";
        }
        return null;
    }

    private RequestError alreadyAnswered() {
        return new RequestError(409, "PASS_ALREADY_ANSWERED", "이미 처리된 요청입니다.");
    }

    private record Answer(TaskPass pass, String invalidReason) {
    }

    private <T> T inTransaction(Work<T> work) throws SQLException {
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
    private interface Work<T> {
        T execute(Connection conn) throws SQLException;
    }
}
