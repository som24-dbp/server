package model.service;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;

import model.dao.ConnectionManager;
import model.dao.ReportDAO;
import model.dao.ReportDAO.Counts;
import model.dao.ReportDAO.PlanState;
import model.domain.DailyReport;
import model.service.GrowthRule.DayResult;
import model.service.GrowthRule.Growth;
import model.service.GrowthRule.Outcome;
import model.service.TeamManager.RequestError;

public class SettlementManager {
    public static final String MANUAL = "MANUAL";
    public static final String AUTO = "AUTO";

    private final ConnectionManager connectionManager;
    private final ReportDAO dao = new ReportDAO();

    public SettlementManager(ConnectionManager connectionManager) {
        this.connectionManager = connectionManager;
    }

    // 하루 마치기: 밀린 날을 먼저 자동 결산한 뒤 오늘을 수동 결산
    public DailyReport finishToday(long userId) throws SQLException {
        // 오전 4시 경계에 걸쳐도 같은 날짜로 처리하도록 오늘 날짜를 한 번만 계산
        LocalDate today = today();
        settlePendingBefore(userId, today);

        return inTransaction(conn -> settle(conn, userId, today, MANUAL));
    }

    // 로그인 시 어제까지 결산하지 않은 날을 오래된 날부터 자동 결산
    public int settlePending(long userId) throws SQLException {
        return settlePendingBefore(userId, today());
    }

    private LocalDate today() throws SQLException {
        try (Connection conn = connectionManager.getConnection()) {
            return dao.today(conn);
        }
    }

    private int settlePendingBefore(long userId, LocalDate today) throws SQLException {
        LocalDate start;

        try (Connection conn = connectionManager.getConnection()) {
            start = dao.findPendingStart(conn, userId);
        }

        if (start == null) {
            return 0;
        }

        int settled = 0;

        // 날짜마다 따로 커밋해서 중간에 실패해도 앞의 결산은 유지
        for (LocalDate date = start; date.isBefore(today); date = date.plusDays(1)) {
            LocalDate target = date;
            inTransaction(conn -> settle(conn, userId, target, AUTO));
            settled++;
        }

        return settled;
    }

    public DailyReport getReport(long userId, LocalDate date) throws SQLException {
        try (Connection conn = connectionManager.getConnection()) {
            DailyReport report = dao.findByDate(conn, userId, date);

            if (report == null) {
                throw new RequestError(404, "REPORT_NOT_FOUND", "성적표를 찾을 수 없습니다.");
            }

            return report;
        }
    }

    public List<DailyReport> getHistory(long userId) throws SQLException {
        try (Connection conn = connectionManager.getConnection()) {
            return dao.findList(conn, userId);
        }
    }

    // 성적표의 미완료 항목을 다음 날 계획 후보로 이월
    public DailyReport carry(long userId, LocalDate date, List<Long> itemIds)
            throws SQLException {
        if (itemIds == null || itemIds.isEmpty()) {
            throw new IllegalArgumentException("이월할 항목을 선택해 주세요.");
        }

        return inTransaction(conn -> {
            DailyReport report = dao.findByDate(conn, userId, date);

            if (report == null) {
                throw new RequestError(404, "REPORT_NOT_FOUND", "성적표를 찾을 수 없습니다.");
            }

            // 다음 날이 이미 지난 성적표는 이월 불가
            if (date.isBefore(dao.today(conn).minusDays(1))) {
                throw new RequestError(409, "CARRY_EXPIRED", "지난 성적표의 항목은 이월할 수 없습니다.");
            }

            for (long itemId : itemIds) {
                if (dao.carry(conn, userId, report.planId(), itemId) != 1) {
                    throw new IllegalArgumentException(
                            "미완료이고 아직 담당 중인 항목만 이월할 수 있습니다.");
                }
            }

            return dao.findByPlan(conn, report.planId());
        });
    }

    private DailyReport settle(Connection conn, long userId, LocalDate date, String type)
            throws SQLException {
        Growth before = dao.lockGrowth(conn, userId);

        if (before == null) {
            throw new RequestError(404, "USER_NOT_FOUND", "회원을 찾을 수 없습니다.");
        }

        PlanState plan = dao.findPlan(conn, userId, date);

        if (plan == null) {
            plan = new PlanState(dao.insertEmptyPlan(conn, userId, date), false, false);
        }

        // 이미 결산된 날은 기존 성적표 반환 (마감된 성적표는 수정하지 않음)
        DailyReport existing = dao.findByPlan(conn, plan.planId());
        if (existing != null) {
            return existing;
        }

        dao.markResults(conn, plan.planId());
        Counts counts = dao.countResults(conn, plan.planId());

        boolean hadCandidates = plan.rest() || plan.confirmed()
                || dao.hadCandidates(conn, userId, date);

        Outcome outcome = GrowthRule.calculate(before, new DayResult(
                plan.rest(), plan.confirmed(), hadCandidates,
                counts.target(), counts.done(), counts.important(), counts.importantDone()));

        // PLAN_ITEM 결과, DAILY_REPORT, USER_INFO 성장 값을 한 트랜잭션으로 반영
        dao.insertReport(conn, plan.planId(), counts, outcome, type);
        dao.updateGrowth(conn, userId, outcome, date);

        DailyReport report = dao.findByPlan(conn, plan.planId());
        if (report == null) {
            throw new SQLException("저장한 성적표를 읽지 못했습니다.");
        }
        return report;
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
