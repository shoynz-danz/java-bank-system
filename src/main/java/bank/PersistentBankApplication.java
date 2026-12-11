package bank;

import bank.adapters.JdbcAccountRepository;
import bank.adapters.JdbcTransactionJournal;
import bank.application.AccountService;
import bank.application.BankReports;
import bank.db.DbConfig;
import bank.db.DbConnectionFactory;
import bank.domain.AccountNumber;
import bank.domain.BankOperation;

import java.util.List;

// 05.12 этап 6: проверка журнала операций в PostgreSQL, rollback при сбое журнала и отчётов
public class PersistentBankApplication {

    public static void main(String[] args) {
        DbConfig config = DbConfig.load();
        DbConnectionFactory factory = new DbConnectionFactory(config);
        factory.checkConnection();

        JdbcAccountRepository repository = new JdbcAccountRepository(factory);
        JdbcTransactionJournal journal = new JdbcTransactionJournal(factory);
        AccountService accountService = new AccountService(factory, repository, journal);
        TransferService transferService = new TransferService(
                new NoCommission(), msg -> {}, factory, repository, journal
        );

        AccountNumber acc1 = new AccountNumber("0000000031");
        AccountNumber acc2 = new AccountNumber("0000000032");
        AccountNumber acc3 = new AccountNumber("0000000033");

        if (accountService.find(acc1).isEmpty()) {
            System.out.println("=== Первый запуск: выполняем пополнение, списание, перевод и сбой журнала ===");
            accountService.open(new DebitAccount(acc1, "Ivan", 1000.0));
            accountService.open(new DebitAccount(acc2, "Petr", 500.0));
            accountService.open(new DebitAccount(acc3, "Anna", 2000.0));

            accountService.deposit(acc1, 300.0);
            accountService.withdraw(acc1, 200.0);
            transferService.transfer(acc1, acc2, 100.0);
            accountService.deposit(acc3, 500.0); // операция по чужому счёту

            // отказ по нехватке средств (сохранится со статусом REJECTED отдельно после отката)
            try {
                transferService.transfer(acc1, acc2, 9000.0);
            } catch (InsufficientFundsException e) {
                System.out.println("Бизнес-отказ зафиксирован: " + e.getMessage());
            }

            // имитация ошибки записи в журнал (должен сработать rollback всего перевода)
            JdbcTransactionJournal brokenJournal = new JdbcTransactionJournal(
                    factory,
                    () -> { throw new IllegalStateException("Искусственная ошибка записи журнала"); }
            );
            TransferService brokenJournalTransfer = new TransferService(
                    new NoCommission(), msg -> {}, factory, repository, brokenJournal
            );

            try {
                brokenJournalTransfer.transfer(acc1, acc2, 250.0);
            } catch (IllegalStateException e) {
                System.out.println("Ошибка журнала поймана: " + e.getMessage());
            }

            System.out.println("Балансы после ошибки журнала (новое соединение): "
                    + "acc1=" + repository.findById(acc1).orElseThrow().getBalance()
                    + ", acc2=" + repository.findById(acc2).orElseThrow().getBalance());
            System.out.println("Перезапустите приложение ещё раз для проверки чтения истории после рестарта.");
        } else {
            System.out.println("=== Повторный запуск JVM: читаем историю операций из PostgreSQL ===");
        }

        List<BankOperation> all = journal.findAll();
        System.out.println("\nВсе операции в БД (" + all.size() + "):");
        for (BankOperation op : all) {
            System.out.println("  #" + op.id() + " " + op.type() + " " + op.status()
                    + " from=" + op.fromAccount() + " to=" + op.toAccount()
                    + " amount=" + op.amount() + (op.errorMessage() != null ? " err=" + op.errorMessage() : ""));
        }

        List<BankOperation> acc1History = journal.findByAccount(acc1);
        System.out.println("\nИстория только по счёту " + acc1.value() + " (без чужого " + acc3.value() + "):");
        for (BankOperation op : acc1History) {
            System.out.println("  #" + op.id() + " " + op.type() + " " + op.status() + " amount=" + op.amount());
        }

        System.out.println("\nОтчёт (Stream API) успешных операций: "
                + BankReports.successfulOperations(all).size()
                + ", сумма=" + BankReports.totalSuccessfulAmount(all));
        System.out.println("Отчёт (SQL SUM) сумма успешных операций: " + journal.totalSuccessfulAmount());
        System.out.println("Сводка по счетам (существующий BankReports): "
                + BankReports.countByAccount(journal.findAllAsTransactions()));
    }
}