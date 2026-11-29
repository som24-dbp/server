package model.dao;

import java.io.IOException;
import java.io.InputStream;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Properties;

import org.apache.commons.dbcp2.BasicDataSource;

public class ConnectionManager implements AutoCloseable {
    private final BasicDataSource dataSource;

    public ConnectionManager() throws IOException {
        Properties properties = new Properties();
        
        // src/main/resources의 DB 설정 파일을 읽음
        try (InputStream input = getClass().getResourceAsStream("/context.properties")) {
            if (input == null) {
                throw new IOException("src/main/resources/context.properties가 필요합니다.");
            }
            properties.load(input);
        }

        // DBCP 연결 설정을 팀 프로젝트의 설정 키에 맞춰 사용할 것!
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
    public void close() throws SQLException {
        // 확인 프로그램이 끝나면 커넥션 풀도 닫음
        dataSource.close();
    }
}