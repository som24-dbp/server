package model.dao;

import java.sql.Connection;
import java.time.LocalDate;

import model.domain.DailyReport;
import model.domain.DailyReport.Item;

// 테스트 데이터의 성적표 조회 확인 (조회만 하므로 DB를 바꾸지 않음)
public class ReportDaoCheck {

    public static void main(String[] args) throws Exception {
        if (args.length != 1) {
            System.out.println("Program arguments에 테스트 회원의 USER_ID를 입력하세요.");
            return;
        }

        long userId = Long.parseLong(args[0]);

        try (ConnectionManager manager = new ConnectionManager();
             Connection connection = manager.getConnection()) {
            ReportDAO dao = new ReportDAO();

            System.out.println("오늘(오전 4시 기준): " + dao.today(connection));
            System.out.println("자동 결산 시작 날짜: " + dao.findPendingStart(connection, userId));
            System.out.println("현재 성장 값: " + dao.lockGrowth(connection, userId));

            for (DailyReport report : dao.findList(connection, userId)) {
                System.out.printf("%s 대상 %d 완료 %d 인계 %d 포인트 %+d → %d 연속 %d Lv%d→%d (%s)%n",
                        report.date(), report.targetCount(), report.doneCount(),
                        report.handoverCount(), report.pointChange(), report.pointAfter(),
                        report.streakAfter(), report.levelBefore(), report.levelAfter(),
                        report.settleType());

                DailyReport detail = dao.findByDate(
                        connection, userId, LocalDate.parse(report.date()));
                for (Item item : detail.items()) {
                    System.out.println("    - " + item.title() + " " + item.result()
                            + (item.important() ? " (중요)" : ""));
                }
            }

            // FOR UPDATE 잠금 해제
            connection.rollback();
        }
    }
}
