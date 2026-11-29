package model.dao;

import java.sql.Connection;

import model.dto.CategoryListItem;

public class CategoryDaoCheck {

    public static void main(String[] args) throws Exception {
        if (args.length != 1) {
            System.out.println("Program arguments에 테스트 회원의 USER_ID를 입력하세요.");
            return;
        }

        long userId = Long.parseLong(args[0]);

        try (ConnectionManager manager = new ConnectionManager();
             Connection connection = manager.getConnection()) {
            CategoryDAO dao = new CategoryDAO();

            // 테스트로 만든 행을 되돌릴 수 있도록 자동 커밋을 끈다.
            connection.setAutoCommit(false);

            try {
                CategoryListItem created =
                        dao.insert(connection, userId, "카테고리 등록 테스트");

                // 같은 연결에서 방금 등록한 ID와 이름이 조회되는지 확인한다.
                boolean found = false;
                for (CategoryListItem category : dao.findByUserId(connection, userId)) {
                    if (created.getId().equals(category.getId())
                            && created.getName().equals(category.getName())) {
                        found = true;
                        break;
                    }
                }
                
                // 방금 등록한 테스트 카테고리의 이름만 변경
                String newName = "카테고리 이름 수정 테스트";
                int updated = dao.updateName(connection, userId, created.getId(), newName);

                // 같은 ID의 카테고리가 새 이름으로 조회되는지 확인
                boolean renamed = dao.findByUserId(connection, userId).stream()
                        .anyMatch(category -> created.getId().equals(category.getId())
                                && newName.equals(category.getName()));

                System.out.println("수정된 행 수: " + updated);
                System.out.println("수정 후 이름 확인: " + renamed);

                System.out.println("생성된 카테고리 ID: " + created.getId());
                System.out.println("등록 후 목록에서 확인: " + found);
                
                // 이번 실행에서 등록한 테스트 카테고리를 삭제
                int deleted = dao.delete(connection, userId, created.getId());

                boolean stillExists = dao.findByUserId(connection, userId).stream().anyMatch(category -> created.getId().equals(category.getId()));

                System.out.println("삭제된 행 수: " + deleted);
                System.out.println("삭제 후 목록에 남아 있음: " + stillExists);
                
            } finally {
                // 확인이 끝나거나 오류가 발생하면 테스트 등록을 되돌린다.
                connection.rollback();
            }
        }
    }
}