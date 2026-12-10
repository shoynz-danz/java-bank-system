package bank.db;

import org.postgresql.ds.PGSimpleDataSource;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

// 05.12 этап 1: получение Connection через PGSimpleDataSource
public class DbConnectionFactory {

    private final PGSimpleDataSource dataSource;

    public DbConnectionFactory(DbConfig config) {
        this.dataSource = new PGSimpleDataSource();
        this.dataSource.setURL(config.url());
        this.dataSource.setUser(config.user());
        this.dataSource.setPassword(config.password());
    }

    public Connection getConnection() throws SQLException {
        return dataSource.getConnection();
    }

    public void checkConnection() {
        try (Connection c = getConnection();
             PreparedStatement ps = c.prepareStatement("SELECT 1");
             ResultSet rs = ps.executeQuery()) {
            if (!rs.next() || rs.getInt(1) != 1) {
                throw new IllegalStateException("БД не ответила на SELECT 1");
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Нет подключения к БД: " + e.getMessage(), e);
        }
    }
}