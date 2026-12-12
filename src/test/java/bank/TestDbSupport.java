package bank;

import bank.db.DbConfig;
import bank.db.DbConnectionFactory;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Properties;

// 05.12 этап 8: помощник для запуска интеграционных тестов на отдельной БД bank_test
final class TestDbSupport {

    private TestDbSupport() {
    }

    static DbConfig loadTestConfig() {
        String url = System.getenv("TEST_DB_URL");
        String user = System.getenv("TEST_DB_USER");
        String password = System.getenv("TEST_DB_PASSWORD");
        if (isNotBlank(url) && isNotBlank(user) && isNotBlank(password)) {
            return new DbConfig(url.trim(), user.trim(), password.trim());
        }

        DbConfig base = DbConfig.load();
        Properties props = readLocalProperties();
        String propUrl = props.getProperty("db.test.url");
        String testUrl = isNotBlank(propUrl) ? propUrl.trim() : deriveTestUrl(base.url());
        return new DbConfig(testUrl, base.user(), base.password());
    }

    static void ensureSchema(DbConnectionFactory factory) throws IOException, SQLException {
        String schemaSql = Files.readString(Path.of("src/main/resources/db/schema.sql"));
        try (Connection c = factory.getConnection();
             Statement st = c.createStatement()) {
            st.execute(schemaSql);
        }
    }

    static void cleanDatabase(DbConnectionFactory factory) throws SQLException {
        try (Connection c = factory.getConnection();
             Statement st = c.createStatement()) {
            st.execute("TRUNCATE TABLE transactions, accounts RESTART IDENTITY CASCADE");
        }
    }

    static double readBalanceDirect(DbConnectionFactory factory, String accountNumber) throws SQLException {
        try (Connection c = factory.getConnection();
             PreparedStatement ps = c.prepareStatement("SELECT balance FROM accounts WHERE account_number = ?")) {
            ps.setString(1, accountNumber);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    throw new IllegalStateException("Счёт не найден в БД: " + accountNumber);
                }
                return rs.getBigDecimal("balance").doubleValue();
            }
        }
    }

    static int countTransactionsDirect(DbConnectionFactory factory) throws SQLException {
        try (Connection c = factory.getConnection();
             PreparedStatement ps = c.prepareStatement("SELECT COUNT(*) FROM transactions");
             ResultSet rs = ps.executeQuery()) {
            rs.next();
            return rs.getInt(1);
        }
    }

    private static String deriveTestUrl(String baseUrl) {
        int queryIdx = baseUrl.indexOf('?');
        String pathPart = queryIdx >= 0 ? baseUrl.substring(0, queryIdx) : baseUrl;
        String queryPart = queryIdx >= 0 ? baseUrl.substring(queryIdx) : "";
        int slashIdx = pathPart.lastIndexOf('/');
        return pathPart.substring(0, slashIdx + 1) + "bank_test" + queryPart;
    }

    private static Properties readLocalProperties() {
        Properties props = new Properties();
        Path path = Path.of("db.properties");
        if (Files.exists(path)) {
            try (InputStream in = Files.newInputStream(path)) {
                props.load(in);
            } catch (IOException ignored) {
            }
        }
        return props;
    }

    private static boolean isNotBlank(String s) {
        return s != null && !s.isBlank();
    }
}