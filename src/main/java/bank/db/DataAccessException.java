package bank.db;

// 05.12 этап 3: ошибка инфраструктуры при работе с БД
public class DataAccessException extends RuntimeException {
    public DataAccessException(String message, Throwable cause) {
        super(message, cause);
    }
}