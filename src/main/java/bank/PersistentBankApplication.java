package bank;

import bank.adapters.InMemoryAccountRepository;
import bank.adapters.JdbcAccountRepository;
import bank.db.DbConfig;
import bank.db.DbConnectionFactory;
import bank.domain.AccountNumber;
import bank.domain.BankAccount;
import bank.ports.AccountRepository;

import java.util.List;
import java.util.Optional;

// 05.12 этап 3: точка сборки с выбором JDBC-репозитория и проверкой сохранности после перезапуска
public class PersistentBankApplication {

    public static void main(String[] args) {
        DbConfig config = DbConfig.load();
        DbConnectionFactory factory = new DbConnectionFactory(config);
        factory.checkConnection();

        AccountRepository repository = createRepository("jdbc", factory);

        if (repository.findAll().isEmpty()) {
            System.out.println("БД пуста, создаём 3 счёта...");
            repository.create(new DebitAccount("0000000001", "Ivan", 1000.0));
            repository.create(new SavingsAccount("0000000002", "Petr", 5000.0, 1000.0));
            repository.create(new CreditAccount("0000000003", "Anna", 1000.0, 5000.0));

            try {
                repository.create(new DebitAccount("0000000001", "Duplicate", 500.0));
            } catch (IllegalStateException e) {
                System.out.println("Дубликат отклонён: " + e.getMessage());
            }
        } else {
            System.out.println("Повторный запуск JVM — читаем счета из PostgreSQL:");
        }

        List<BankAccount> all = repository.findAll();
        for (BankAccount acc : all) {
            System.out.println("  " + acc);
        }

        Optional<BankAccount> found = repository.findById(new AccountNumber("0000000002"));
        System.out.println("Поиск 0000000002: " + found.map(Object::toString).orElse("не найден"));

        Optional<BankAccount> missing = repository.findById(new AccountNumber("9999999999"));
        System.out.println("Поиск 9999999999: " + (missing.isEmpty() ? "не найден (OK)" : missing.get()));
    }

    private static AccountRepository createRepository(String mode, DbConnectionFactory factory) {
        return switch (mode) {
            case "jdbc" -> new JdbcAccountRepository(factory);
            case "memory" -> new InMemoryAccountRepository();
            default -> throw new IllegalArgumentException("Неизвестный режим хранилища: " + mode);
        };
    }
}