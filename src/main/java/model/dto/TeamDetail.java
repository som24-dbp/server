package model.dto;

import java.time.LocalDate;
import java.util.List;

// 팀 요약과 팀원·작업 목록을 담는 상세 응답
public record TeamDetail(TeamSummary team, List<Member> members, List<Task> tasks) {

    public record Member(long userId, String nickname, String characterType, String joinedAt) {
    }

    public record Task(long id, String title, String description, int importance,
                       String dueDate, String status, long ownerId, String ownerNickname,
                       String createdAt, String completedAt, int priorityScore,
                       boolean inTodayPlan) {
    }

    public record TaskInput(String title, String description, Integer importance,
                            LocalDate dueDate, long assigneeId) {
    }
}