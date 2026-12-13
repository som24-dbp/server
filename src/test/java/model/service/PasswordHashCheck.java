package model.service;

// 비밀번호 해시가 테스트 데이터(test1234의 SHA-256)와 같은 형식인지 확인 (DB 없이 실행)
public class PasswordHashCheck {

    public static void main(String[] args) {
        String expected = "937e8d5fbb48bd4949536cd65b8d35c426b80d2f830c5c308e2cdec422ae2244";
        String actual = UserManager.hash("test1234");

        System.out.println("test1234 해시: " + actual);
        System.out.println("테스트 데이터와 일치: " + expected.equals(actual));

        if (!expected.equals(actual)) {
            System.exit(1);
        }
    }
}
