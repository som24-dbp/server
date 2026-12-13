package model.service;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import model.dao.ConnectionManager;
import model.dao.PlanDAO;
import model.dao.PlanDAO.PlanRow;
import model.domain.DailyPlan;
import model.dto.PlanCandidate;
import model.service.TeamManager.RequestError;

public class PlanManager {
    private static final int ORACLE_UNIQUE_VIOLATION = 1;

    private final ConnectionManager connectionManager;
    private final PlanDAO dao = new PlanDAO();

    // 오늘 계획과 계획 후보
    public record TodayView(DailyPlan plan, List<PlanCandidate> candidates) {
    }

    public PlanManager(ConnectionManager connectionManager) {
        this.connectionManager = connectionManager;
    }

    public TodayView getToday(long userId) throws SQLException {
        try (Connection conn = connectionManager.getConnection()) {
            return readToday(conn, userId, dao.today(conn));
        }
    }

    // 오늘 계획 확정: DAILY_PLAN 확정 + PLAN_ITEM 여러 건을 한 트랜잭션으로
    public TodayView confirm(long userId, List<Long> todoIds) throws SQLException {
        Set<Long> ids = todoIds == null ? Set.of() : new LinkedHashSet<>(todoIds);

        if (ids.isEmpty()) {
            throw new IllegalArgumentException("계획에 넣을 작업을 1개 이상 선택해 주세요.");
        }

        return inTransaction(conn -> {
            LocalDate today = dao.today(conn);
            PlanRow plan = dao.lockOrCreate(conn, userId, today);
            requireOpen(plan);

            if (plan.rest()) {
                throw new RequestError(409, "REST_DAY", "휴식일에는 계획을 확정할 수 없습니다.");
            }
            if (plan.confirmed()) {
                throw new RequestError(409, "ALREADY_CONFIRMED", "오늘 계획은 이미 확정했습니다.");
            }

            for (long todoId : ids) {
                if (dao.insertItem(conn, userId, plan.id(), todoId, false) != 1) {
                    throw notCandidate();
                }
            }

            dao.confirm(conn, plan.id());
            return readToday(conn, userId, today);
        });
    }

    // 확정 후 추가: ADDED_LATE = 'Y'
    public TodayView addItem(long userId, long todoId) throws SQLException {
        return inTransaction(conn -> {
            LocalDate today = dao.today(conn);
            PlanRow plan = dao.lock(conn, userId, today);

            if (plan == null || !plan.confirmed()) {
                throw new RequestError(409, "PLAN_NOT_CONFIRMED", "오늘 계획을 먼저 확정해 주세요.");
            }
            requireOpen(plan);

            if (dao.hasItem(conn, plan.id(), todoId)) {
                throw new RequestError(409, "ALREADY_IN_PLAN", "이미 오늘 계획에 있는 작업입니다.");
            }
            if (dao.insertItem(conn, userId, plan.id(), todoId, true) != 1) {
                throw notCandidate();
            }

            return readToday(conn, userId, today);
        });
    }

    // 휴식일 지정 (같은 주 월~일에 1번)
    public TodayView markRest(long userId) throws SQLException {
        return inTransaction(conn -> {
            LocalDate today = dao.today(conn);
            PlanRow plan = dao.lockOrCreate(conn, userId, today);
            requireOpen(plan);

            if (plan.confirmed()) {
                throw new RequestError(409, "ALREADY_CONFIRMED", "이미 확정한 계획은 휴식일로 바꿀 수 없습니다.");
            }
            if (!plan.rest()) {
                if (dao.countRestInWeek(conn, userId, today) > 0) {
                    throw new RequestError(409, "REST_LIMIT", "휴식일은 한 주에 한 번만 지정할 수 있습니다.");
                }
                dao.markRest(conn, plan.id(), true);
            }

            return readToday(conn, userId, today);
        });
    }

    // 휴식일 취소 (결산 전에만)
    public TodayView cancelRest(long userId) throws SQLException {
        return inTransaction(conn -> {
            LocalDate today = dao.today(conn);
            PlanRow plan = dao.lock(conn, userId, today);

            if (plan == null || !plan.rest()) {
                throw new RequestError(409, "NOT_REST_DAY", "오늘은 휴식일이 아닙니다.");
            }
            requireOpen(plan);

            dao.markRest(conn, plan.id(), false);
            return readToday(conn, userId, today);
        });
    }

    // 처리한 계획과 같은 날짜로 응답 (오전 4시 경계에 걸쳐도 다른 날 계획을 돌려주지 않음)
    private TodayView readToday(Connection conn, long userId, LocalDate today)
            throws SQLException {
        return new TodayView(dao.findByDate(conn, userId, today),
                dao.findPlanCandidates(conn, userId, today));
    }

    private void requireOpen(PlanRow plan) {
        if (plan.settled()) {
            throw new RequestError(409, "ALREADY_SETTLED", "오늘은 이미 하루를 마쳤습니다.");
        }
    }

    private RequestError notCandidate() {
        return new RequestError(400, "INVALID_TODO",
                "내가 담당하는 미완료 작업만 계획에 넣을 수 있습니다.");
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

                // 같은 날 계획 생성이나 같은 작업 추가가 동시에 일어난 경우
                if (e instanceof SQLException sql && sql.getErrorCode() == ORACLE_UNIQUE_VIOLATION) {
                    throw new RequestError(409, "CONFLICT", "다른 요청과 겹쳤습니다. 다시 시도해 주세요.");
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
