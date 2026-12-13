package model.domain;

// 계획 항목. 제목·점수·중요 여부는 확정 당시 값, todoStatus는 현재 작업 상태
public record PlanItem(
        long id, Long todoId, Long teamId, String title, Integer scoreSnapshot,
        boolean important, boolean addedLate, String result, boolean carried,
        String todoStatus) {
}
