package controller.user;

import jakarta.servlet.http.HttpSession;

public final class UserSessionUtils {

    public static final String USER_SESSION_KEY = "userId";

    private UserSessionUtils() {
    }

    public static Long getLoginUserId(HttpSession session) {
        if (session == null) {
            return null;
        }
        return (Long) session.getAttribute(USER_SESSION_KEY);
    }
}