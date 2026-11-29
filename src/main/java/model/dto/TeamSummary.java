package model.dto;

// 팀 목록과 팀 생성·참여 응답 공통 데이터
public record TeamSummary(
        long id, String name, String inviteCode, long leaderId, String leaderNickname,
        String createdAt, String myRole, int memberCount, int taskCount, int completedTaskCount) {
}