package model.domain;

import java.util.List;

// 하루 성적표 (DAILY_REPORT + DAILY_PLAN + PLAN_ITEM 결과)
public record DailyReport(
        long id, long planId, String date, boolean rest, boolean confirmed,
        int targetCount, int doneCount, int importantCount, int importantDone,
        int handoverCount, int pointChange, int pointAfter, int streakAfter,
        int levelBefore, int levelAfter, String settleType, String settledAt,
        List<Item> items) {

    // 성적표에 표시하는 계획 항목 결과 (작업이 삭제되면 todoId는 null)
    public record Item(
            long id, Long todoId, String title, Integer scoreSnapshot, boolean important,
            boolean addedLate, String result, boolean carried) {
    }

    public DailyReport withItems(List<Item> newItems) {
        return new DailyReport(id, planId, date, rest, confirmed, targetCount, doneCount,
                importantCount, importantDone, handoverCount, pointChange, pointAfter,
                streakAfter, levelBefore, levelAfter, settleType, settledAt, newItems);
    }
}
