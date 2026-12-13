package model.dto;

// 오늘 계획에 넣을 수 있는 미완료 작업 (개인 투두 + 내가 담당인 팀 작업)
public record PlanCandidate(
        long id, String title, int importance, String dueDate, String status,
        int priorityScore, Long categoryId, String categoryName, Long teamId, String teamName,
        boolean inTodayPlan, boolean carried) {
}
