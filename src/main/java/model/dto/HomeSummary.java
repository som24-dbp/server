package model.dto;

// 홈 화면: 캐릭터 성장 상태 + 오늘 계획 요약 + 받은 패스 수
public record HomeSummary(
        long userId, String nickname, String characterType,
        int level, int growthPoint, int streakDays,
        String today, Long planId, boolean confirmed, boolean rest, boolean settled,
        int targetCount, int doneCount, int handoverCount, int pendingPassCount) {
}
