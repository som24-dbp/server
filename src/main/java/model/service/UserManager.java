package model.service;

import java.sql.SQLException;

import model.dao.UserDAO;
import model.domain.User;

public class UserManager {

    private static final int ORACLE_UNIQUE_CONSTRAINT_VIOLATION = 1;

    private final UserDAO userDAO = new UserDAO();

    public User loginWithGoogle(String googleSub, String email) throws Exception {
        User existingUser = userDAO.findUserByGoogleSub(googleSub);
        if (existingUser != null) {
            return existingUser;
        }

        try {
            userDAO.createGoogleUser(googleSub, email);
        } catch (SQLException e) {
            if (e.getErrorCode() == ORACLE_UNIQUE_CONSTRAINT_VIOLATION) {
                User registeredUser = userDAO.findUserByGoogleSub(googleSub);
                if (registeredUser != null) {
                    return registeredUser;
                }
            }
            throw e;
        }

        User createdUser = userDAO.findUserByGoogleSub(googleSub);
        if (createdUser == null) {
            throw new SQLException("등록한 구글 회원을 다시 조회하지 못했습니다.");
        }
        return createdUser;
    }
}