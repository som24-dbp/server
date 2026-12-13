package model.service;

// 하루 결산의 포인트·연속 일수·레벨 계산 규칙 (DB를 사용하지 않는 순수 계산)
public final class GrowthRule {
    public static final int MIN_POINT = 0;
    public static final int MAX_POINT = 100;
    public static final int MIN_LEVEL = 1;
    public static final int MAX_LEVEL = 5;

    // 레벨별 최소 점수 (인덱스 = 레벨)
    private static final int[] LEVEL_MIN_POINT = {0, 0, 11, 31, 51, 81};

    public static final int ALL_DONE = 10;
    public static final int IMPORTANT_DONE = 4;
    public static final int PARTIAL_DONE = 1;
    public static final int NO_CHANGE = 0;
    public static final int FAILED = -5;

    private GrowthRule() {
    }

    // 결산 전 회원의 성장 값
    public record Growth(int level, int point, int streak) {
    }

    // 결산할 날의 계획 상태와 항목 결과 집계
    public record DayResult(boolean rest, boolean confirmed, boolean hadCandidates,
                            int targetCount, int doneCount,
                            int importantCount, int importantDone) {
    }

    // 결산 결과 (성적표에 저장하는 값)
    public record Outcome(int pointChange, int pointAfter, int streakAfter,
                          int levelBefore, int levelAfter) {
    }

    public static Outcome calculate(Growth before, DayResult day) {
        int level = clamp(before.level(), MIN_LEVEL, MAX_LEVEL);
        int point = clamp(before.point(), MIN_POINT, MAX_POINT);
        int streak = Math.max(0, before.streak());

        int change;
        boolean keepStreak = false;
        boolean addStreak = false;

        // 위에서부터 첫 번째로 맞는 조건 적용
        if (day.rest()) {
            change = NO_CHANGE;
            keepStreak = true;
        } else if (day.confirmed() && day.targetCount() == 0) {
            // 확정했지만 모두 인계되어 평가 대상이 없는 날
            change = NO_CHANGE;
            keepStreak = true;
        } else if (!day.confirmed() && !day.hadCandidates()) {
            // 미완료 후보가 없어 확정할 수 없었던 날
            change = NO_CHANGE;
            keepStreak = true;
        } else if (day.targetCount() > 0 && day.doneCount() >= day.targetCount()) {
            change = ALL_DONE;
            addStreak = true;
        } else if (day.doneCount() > 0 && day.importantCount() > 0
                && day.importantDone() >= day.importantCount()) {
            change = IMPORTANT_DONE;
        } else if (day.doneCount() > 0) {
            change = PARTIAL_DONE;
        } else {
            // 완료 0개 또는 계획 미확정
            change = FAILED;
        }

        int pointAfter = clamp(point + change, MIN_POINT, MAX_POINT);
        int streakAfter = keepStreak ? streak : addStreak ? streak + 1 : 0;
        int levelAfter = level;

        if (level < MAX_LEVEL && pointAfter >= LEVEL_MIN_POINT[level + 1] && streakAfter >= 2) {
            // 승급 후 연속 일수 초기화
            levelAfter = level + 1;
            streakAfter = 0;
        } else if (level > MIN_LEVEL && pointAfter < LEVEL_MIN_POINT[level]) {
            levelAfter = level - 1;
        }

        return new Outcome(change, pointAfter, streakAfter, level, levelAfter);
    }

    public static int minPoint(int level) {
        return LEVEL_MIN_POINT[clamp(level, MIN_LEVEL, MAX_LEVEL)];
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}
