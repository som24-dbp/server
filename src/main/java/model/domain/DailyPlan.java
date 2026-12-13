package model.domain;

import java.util.List;

// 오늘 계획 (DAILY_PLAN + PLAN_ITEM). 계획을 아직 만들지 않았으면 id는 null
public record DailyPlan(
        Long id, String date, boolean rest, boolean confirmed, String confirmedAt,
        boolean settled, List<PlanItem> items) {
}
