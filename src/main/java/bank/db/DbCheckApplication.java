package bank.db;

// 05.12 этап 1: проверка подключения к PostgreSQL
public class DbCheckApplication {

    public static void main(String[] args) {
        DbConfig config = DbConfig.load();
        DbConnectionFactory factory = new DbConnectionFactory(config);
        factory.checkConnection();
        System.out.println("БД подключена: " + config.url());
    }
}