package bank.db;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

// 05.12 этап 1: параметры подключения к БД (env или db.properties)
public record DbConfig(String url, String user, String password) {

    public static DbConfig load() {
        String url = System.getenv("DB_URL");
        String user = System.getenv("DB_USER");
        String password = System.getenv("DB_PASSWORD");

        if (url == null || user == null || password == null) {
            Properties props = new Properties();
            Path path = Path.of("db.properties");
            if (!Files.exists(path)) {
                throw new IllegalStateException("Нет db.properties и не заданы DB_URL, DB_USER, DB_PASSWORD");
            }
            try (InputStream in = Files.newInputStream(path)) {
                props.load(in);
            } catch (IOException e) {
                throw new IllegalStateException("Ошибка чтения db.properties", e);
            }
            if (url == null) url = props.getProperty("db.url");
            if (user == null) user = props.getProperty("db.user");
            if (password == null) password = props.getProperty("db.password");
        }

        if (url == null || url.isBlank() || user == null || user.isBlank() || password == null || password.isBlank()) {
            throw new IllegalStateException("Не заполнены параметры подключения к БД");
        }
        return new DbConfig(url.trim(), user.trim(), password.trim());
    }
}