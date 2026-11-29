package model.dao;

import java.io.IOException;
import java.io.InputStream;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Properties;

import org.apache.commons.dbcp2.BasicDataSource;

public class ConnectionManager {

    private final BasicDataSource ds;

    public ConnectionManager() {
        Properties config = new Properties();

        try (InputStream input = ConnectionManager.class
                .getResourceAsStream("/context.properties")) {
            if (input == null) {
                throw new IllegalStateException(
                        "src/main/resources에 context.properties 파일이 없습니다.");
            }
            config.load(input);
        } catch (IOException e) {
            throw new IllegalStateException("DB 설정 파일을 읽지 못했습니다.", e);
        }

        ds = new BasicDataSource();
        ds.setDriverClassName(config.getProperty("db.driver"));
        ds.setUrl(config.getProperty("db.url"));
        ds.setUsername(config.getProperty("db.username"));
        ds.setPassword(config.getProperty("db.password"));
    }

    public Connection getConnection() {
        try {
            return ds.getConnection();
        } catch (SQLException e) {
            e.printStackTrace();
            return null;
        }
    }

    public void close() {
        try {
            ds.close();
        } catch (SQLException e) {
            e.printStackTrace();
        }
    }

    public void printDataSourceStats() {
        System.out.println("NumActive: " + ds.getNumActive());
        System.out.println("NumIdle: " + ds.getNumIdle());
    }
}