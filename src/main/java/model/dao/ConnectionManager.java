package model.dao;

import java.io.IOException;
import java.io.InputStream;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Properties;

import org.apache.commons.dbcp2.BasicDataSource;

public class ConnectionManager implements AutoCloseable {
    private final BasicDataSource dataSource;

    public ConnectionManager() {
        // 팀 DB 접속 설정 로딩
        Properties properties = new Properties();
        try (InputStream input = ConnectionManager.class.getResourceAsStream("/context.properties")) {
            if (input == null) {
                throw new IllegalStateException("context.properties 파일이 없습니다.");
            }
            properties.load(input);
        } catch (IOException e) {
            throw new IllegalStateException("DB 설정을 읽지 못했습니다.", e);
        }

        // 교재 DBCP 연결 풀 설정
        dataSource = new BasicDataSource();
        dataSource.setDriverClassName(properties.getProperty("db.driver"));
        dataSource.setUrl(properties.getProperty("db.url"));
        dataSource.setUsername(properties.getProperty("db.username"));
        dataSource.setPassword(properties.getProperty("db.password"));
    }

    public Connection getConnection() throws SQLException {
        return dataSource.getConnection();
    }

    @Override
    public void close() {
        try {
            dataSource.close();
        } catch (SQLException e) {
            throw new IllegalStateException("DB 연결 풀을 닫지 못했습니다.", e);
        }
    }

    public void printDataSourceStats() {
        // 교재 JDBCUtil의 연결 풀 상태 조회
        System.out.println("NumActive=" + dataSource.getNumActive());
        System.out.println("NumIdle=" + dataSource.getNumIdle());
    }
}