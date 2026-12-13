package model.service;

import model.service.GrowthRule.DayResult;
import model.service.GrowthRule.Growth;
import model.service.GrowthRule.Outcome;

// GrowthRule 단위 테스트 (DB 없이 main으로 실행)
public class GrowthRuleCheck {
    private static int passed;
    private static int failed;

    public static void main(String[] args) {
        conditionRules();
        levelRules();
        testDataScenario();

        System.out.println();
        System.out.println("통과 " + passed + "개, 실패 " + failed + "개");
        if (failed > 0) {
            System.exit(1);
        }
    }

    // 결산 조건별 포인트·연속 일수 변화
    private static void conditionRules() {
        Growth base = new Growth(1, 20, 1);

        check("휴식일", base, rest(), 0, 20, 1, 1);
        check("모두 인계되어 대상 0개", base, day(true, true, 0, 0, 0, 0), 0, 20, 1, 1);
        check("후보가 없어 미확정", base, day(false, false, 0, 0, 0, 0), 0, 20, 1, 1);
        check("전부 완료", base, day(true, true, 3, 3, 1, 1), 10, 30, 0, 2);
        check("일부 완료, 중요 작업 모두 완료", base, day(true, true, 3, 2, 1, 1), 4, 24, 0, 1);
        check("일부 완료, 중요 작업 미완료", base, day(true, true, 3, 2, 2, 1), 1, 21, 0, 1);
        check("일부 완료, 중요 작업 없음", base, day(true, true, 3, 1, 0, 0), 1, 21, 0, 1);
        check("완료 0개", base, day(true, true, 3, 0, 1, 0), -5, 15, 0, 1);
        check("후보가 있었는데 미확정", base, day(false, true, 0, 0, 0, 0), -5, 15, 0, 1);
    }

    // 포인트 범위와 승급·강등
    private static void levelRules() {
        check("포인트 상한 100", new Growth(5, 95, 0), day(true, true, 1, 1, 0, 0), 10, 100, 1, 5);
        check("포인트 하한 0", new Growth(1, 3, 0), day(true, true, 1, 0, 0, 0), -5, 0, 0, 1);
        check("점수는 되지만 연속 1일이면 유지", new Growth(1, 1, 0), day(true, true, 1, 1, 0, 0), 10, 11, 1, 1);
        check("점수와 연속 2일이면 승급", new Growth(1, 10, 1), day(true, true, 1, 1, 0, 0), 10, 20, 0, 2);
        check("Lv2 → Lv3 승급", new Growth(2, 25, 1), day(true, true, 2, 2, 0, 0), 10, 35, 0, 3);
        check("Lv5는 더 오르지 않음", new Growth(5, 90, 5), day(true, true, 1, 1, 0, 0), 10, 100, 6, 5);
        check("현재 레벨 최소 점수 미만이면 강등", new Growth(2, 12, 0), day(true, true, 1, 0, 0, 0), -5, 7, 0, 1);
        check("강등은 한 단계만", new Growth(3, 31, 0), day(true, true, 1, 0, 0, 0), -5, 26, 0, 2);
        check("Lv1은 더 내려가지 않음", new Growth(1, 0, 0), day(true, true, 1, 0, 0, 0), -5, 0, 0, 1);
    }

    // db/02_test_data.sql의 11-26 ~ 11-28 성적표와 같은 값인지 확인
    private static void testDataScenario() {
        Growth una = new Growth(1, 0, 0);
        una = step("우나 11-26 전부 완료", una, day(true, true, 2, 2, 0, 0), 10, 10, 1, 1);
        una = step("우나 11-27 전부 완료, Lv2 승급", una, day(true, true, 1, 1, 0, 0), 10, 20, 0, 2);
        step("우나 11-28 일부 완료(중요 작업 완료)", una, day(true, true, 3, 2, 1, 1), 4, 24, 0, 2);

        Growth jh = new Growth(1, 0, 0);
        jh = step("정현 11-26 일부 완료", jh, day(true, true, 2, 1, 0, 0), 1, 1, 0, 1);
        jh = step("정현 11-27 전부 완료", jh, day(true, true, 1, 1, 0, 0), 10, 11, 1, 1);
        step("정현 11-28 휴식일", jh, rest(), 0, 11, 1, 1);

        Growth aj = new Growth(1, 0, 0);
        aj = step("애진 11-26 전부 완료", aj, day(true, true, 2, 2, 0, 0), 10, 10, 1, 1);
        aj = step("애진 11-27 완료 0개", aj, day(true, true, 1, 0, 0, 0), -5, 5, 0, 1);
        step("애진 11-28 인계 후 전부 완료", aj, day(true, true, 1, 1, 0, 0), 10, 15, 1, 1);

        Growth yj = new Growth(1, 0, 0);
        yj = step("유진 11-26 전부 완료", yj, day(true, true, 1, 1, 0, 0), 10, 10, 1, 1);
        yj = step("유진 11-27 계획 미확정", yj, day(false, true, 0, 0, 0, 0), -5, 5, 0, 1);
        step("유진 11-28 일부 완료", yj, day(true, true, 2, 1, 0, 0), 1, 6, 0, 1);
    }

    private static Growth step(String name, Growth before, DayResult day,
                               int change, int point, int streak, int level) {
        Outcome outcome = check(name, before, day, change, point, streak, level);
        return new Growth(outcome.levelAfter(), outcome.pointAfter(), outcome.streakAfter());
    }

    private static Outcome check(String name, Growth before, DayResult day,
                                 int change, int point, int streak, int level) {
        Outcome actual = GrowthRule.calculate(before, day);
        boolean ok = actual.pointChange() == change && actual.pointAfter() == point
                && actual.streakAfter() == streak && actual.levelAfter() == level
                && actual.levelBefore() == before.level();

        if (ok) {
            passed++;
            System.out.println("[통과] " + name);
        } else {
            failed++;
            System.out.println("[실패] " + name + " 기대: " + change + "/" + point + "/" + streak
                    + "/Lv" + level + ", 실제: " + actual);
        }
        return actual;
    }

    private static DayResult rest() {
        return new DayResult(true, false, true, 0, 0, 0, 0);
    }

    private static DayResult day(boolean confirmed, boolean hadCandidates,
                                 int target, int done, int important, int importantDone) {
        return new DayResult(false, confirmed, hadCandidates, target, done, important, importantDone);
    }
}
