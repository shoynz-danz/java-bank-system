package bank;

import bank.adapters.JdbcAccountRepository;
import bank.db.DbConfig;
import bank.db.DbConnectionFactory;
import bank.domain.AccountNumber;
import bank.domain.BankAccount;
import bank.ports.AccountRepository;

// 05.12 этап 5: проверка транзакционного перевода, rollback при сбое и чтения новым соединением
public class PersistentBankApplication {

    public static void main(String[] args) {
        DbConfig config = DbConfig.load();
        DbConnectionFactory factory = new DbConnectionFactory(config);
        factory.checkConnection();

        JdbcAccountRepository repository = new JdbcAccountRepository(factory);

        AccountNumber accA = new AccountNumber("0000000021");
        AccountNumber accB = new AccountNumber("0000000022");
        AccountNumber missing = new AccountNumber("9999999999");

        TransferService normalTransfer = new TransferService(
                new NoCommission(), msg -> {}, factory, repository
        );
        TransferService crashingTransfer = new TransferService(
                new NoCommission(),
                msg -> {},
                new BlockedAccountRegistry(),
                null,
                factory,
                repository,
                () -> { throw new IllegalStateException("Искусственный сбой после списания"); }
        );

        // Сценарий 1: успешный перевод 100
        resetPair(repository, accA, accB);
        System.out.println("=== Сценарий 1: успешный перевод 100 ===");
        normalTransfer.transfer(accA, accB, 100.0);
        printBalances(repository, accA, accB);

        // Сценарий 2: сбой после списания (rollback)
        resetPair(repository, accA, accB);
        System.out.println("\n=== Сценарий 2: искусственная ошибка после списания ===");
        try {
            crashingTransfer.transfer(accA, accB, 100.0);
        } catch (RuntimeException e) {
            System.out.println("Ошибка поймана: " + e.getMessage());
        }
        printBalances(repository, accA, accB);

        // Сценарий 3: недостаточно средств (перевод 1100)
        resetPair(repository, accA, accB);
        System.out.println("\n=== Сценарий 3: недостаточно средств (1100) ===");
        try {
            normalTransfer.transfer(accA, accB, 1100.0);
        } catch (RuntimeException e) {
            System.out.println("Операция отклонена: " + e.getMessage());
        }
        printBalances(repository, accA, accB);

        // Сценарий 4: несуществующий получатель
        resetPair(repository, accA, accB);
        System.out.println("\n=== Сценарий 4: несуществующий получатель ===");
        try {
            normalTransfer.transfer(accA, missing, 100.0);
        } catch (RuntimeException e) {
            System.out.println("Операция отклонена: " + e.getMessage());
        }
        printBalances(repository, accA, accB);
    }

    private static void resetPair(AccountRepository repository, AccountNumber a, AccountNumber b) {
        resetOne(repository, new DebitAccount(a, "Alice", 1000.0));
        resetOne(repository, new DebitAccount(b, "Bob", 500.0));
    }

    private static void resetOne(AccountRepository repository, BankAccount account) {
        if (repository.findById(account.getNumber()).isEmpty()) {
            repository.create(account);
        } else {
            repository.update(account);
        }
    }

    private static void printBalances(AccountRepository repository, AccountNumber a, AccountNumber b) {
        // каждый findById открывает новое соединение и читает фактическое состояние из БД
        double balA = repository.findById(a).orElseThrow().getBalance();
        double balB = repository.findById(b).orElseThrow().getBalance();
        System.out.println("Из БД (новое соединение): A=" + balA + ", B=" + balB + ", сумма=" + (balA + balB));
    }
}