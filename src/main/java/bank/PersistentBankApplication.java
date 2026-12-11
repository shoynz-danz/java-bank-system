package bank;

import bank.adapters.InMemoryAccountRepository;
import bank.adapters.JdbcAccountRepository;
import bank.application.AccountService;
import bank.db.DbConfig;
import bank.db.DbConnectionFactory;
import bank.domain.AccountNumber;
import bank.domain.BankAccount;
import bank.ports.AccountRepository;

// 05.12 этап 4: проверка открытия, пополнения, списания и закрытия счёта через PostgreSQL
public class PersistentBankApplication {

    public static void main(String[] args) {
        DbConfig config = DbConfig.load();
        DbConnectionFactory factory = new DbConnectionFactory(config);
        factory.checkConnection();

        AccountRepository repository = createRepository("jdbc", factory);
        AccountService accountService = new AccountService(repository);

        AccountNumber accA = new AccountNumber("0000000010");

        if (accountService.isClosed(accA)) {
            System.out.println("Счёт " + accA.value() + " уже закрыт в БД.");
            try {
                accountService.deposit(accA, 100.0);
            } catch (IllegalStateException e) {
                System.out.println("Операция по закрытому счёту отклонена: " + e.getMessage());
            }
            printActiveAccounts(accountService);
            return;
        }

        if (accountService.find(accA).isEmpty()) {
            System.out.println("=== Первый запуск: открываем счёт A и проводим операции ===");
            accountService.open(new DebitAccount(accA, "Alex", 1000.0));
            accountService.deposit(accA, 200.0);
            accountService.withdraw(accA, 300.0);
            System.out.println("Баланс после +200 и -300: " + accountService.find(accA).orElseThrow().getBalance());

            try {
                accountService.withdraw(accA, 1000.0);
            } catch (InsufficientFundsException e) {
                System.out.println("Списание 1000 отклонено: " + e.getMessage());
            }

            System.out.println("Актуальный баланс из БД: " + accountService.find(accA).orElseThrow().getBalance());
            System.out.println("Запустите приложение повторно, чтобы проверить баланс 900.0 и закрытие счёта.");
        } else {
            System.out.println("=== Повторный запуск JVM: читаем счёт A из БД ===");
            BankAccount loaded = accountService.find(accA).orElseThrow();
            System.out.println("Баланс после перезапуска: " + loaded.getBalance());

            boolean closed = accountService.close(accA);
            System.out.println("Счёт закрыт: " + closed);

            try {
                accountService.deposit(accA, 100.0);
            } catch (IllegalStateException e) {
                System.out.println("Пополнение закрытого счёта отклонено: " + e.getMessage());
            }

            try {
                accountService.withdraw(accA, 50.0);
            } catch (IllegalStateException e) {
                System.out.println("Списание с закрытого счёта отклонено: " + e.getMessage());
            }

            System.out.println("Поиск закрытого счёта find(): " + accountService.find(accA).isEmpty());
        }
    }

    private static void printActiveAccounts(AccountService accountService) {
        System.out.println("Активные счета в БД:");
        for (BankAccount acc : accountService.findAll()) {
            System.out.println("  " + acc);
        }
    }

    private static AccountRepository createRepository(String mode, DbConnectionFactory factory) {
        return switch (mode) {
            case "jdbc" -> new JdbcAccountRepository(factory);
            case "memory" -> new InMemoryAccountRepository();
            default -> throw new IllegalArgumentException("Неизвестный режим хранилища: " + mode);
        };
    }
}