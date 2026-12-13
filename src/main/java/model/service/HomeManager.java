package model.service;

import java.sql.Connection;
import java.sql.SQLException;

import model.dao.ConnectionManager;
import model.dao.HomeDAO;
import model.dto.HomeSummary;
import model.service.TeamManager.RequestError;

public class HomeManager {
    private final ConnectionManager connectionManager;
    private final HomeDAO dao = new HomeDAO();

    public HomeManager(ConnectionManager connectionManager) {
        this.connectionManager = connectionManager;
    }

    public HomeSummary getHome(long userId) throws SQLException {
        try (Connection conn = connectionManager.getConnection()) {
            HomeSummary home = dao.find(conn, userId);

            if (home == null) {
                throw new RequestError(404, "USER_NOT_FOUND", "회원을 찾을 수 없습니다.");
            }
            return home;
        }
    }
}
