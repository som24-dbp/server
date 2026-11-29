package model.dao;

import model.domain.User;

public class UserDAOTest {

    public static void main(String[] args) throws Exception {
        UserDAO dao = new UserDAO();

        User emailUser = dao.findUserByEmail("una@somtodo.test");
        if (emailUser == null) {
            throw new AssertionError("테스트 회원을 찾지 못했습니다.");
        }
        System.out.println("이메일 조회 성공: " + emailUser.getEmail());

        User googleUser = dao.findUserByGoogleSub("__somtodo_test_missing__");
        if (googleUser != null) {
            throw new AssertionError("존재하지 않아야 할 구글 식별자로 회원이 조회됐습니다.");
        }
        System.out.println("미등록 구글 계정 조회 성공: null");
    }
}