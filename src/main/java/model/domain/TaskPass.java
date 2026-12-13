package model.domain;

// 할 일 패스 요청 (TASK_PASS + 작업·팀·회원 정보)
public record TaskPass(
        long id, long todoId, String todoTitle, String todoStatus, Long teamId, String teamName,
        long fromUserId, String fromNickname, long toUserId, String toNickname,
        String message, String status, String requestedAt, String respondedAt) {
}
