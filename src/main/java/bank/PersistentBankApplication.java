package bank;

import bank.adapters.JdbcAccountRepository;
import bank.adapters.JdbcTransactionJournal;
import bank.adapters.JpaAccountRepository;
import bank.application.AccountService;
import bank.db.DbConfig;
import bank.db.DbConnectionFactory;
import bank.domain.AccountNumber;
import bank.jpa.JpaFactory;
import bank.ports.AccountRepository;
import jakarta.persistence.EntityManagerFactory;

// 05.12 этап 7: точка сборки с переключением JDBC / JPA и проверкой Dirty Checking
public class PersistentBankApplication {

    public static void main(String[] args) {
        String mode = args.length > 0 ? args[0] : "jpa";

        DbConfig config = DbConfig.load();
        DbConnectionFactory connectionFactory = new DbConnectionFactory(config);
        connectionFactory.checkConnection();

        EntityManagerFactory emf = "jpa".equals(mode) ? JpaFactory.create(config) : null;
        try {
            AccountRepository repository = createRepository(mode, connectionFactory, emf);
            AccountService accountService = new AccountService(repository);

            if ("jpa".equals(mode)) {
                runJpaDemo((JpaAccountRepository) repository, accountService, new JdbcAccountRepository(connectionFactory));
            } else {
                JdbcTransactionJournal journal = new JdbcTransactionJournal(connectionFactory);
                TransferService transferService = new TransferService(
                        new NoCommission(), msg -> {}, connectionFactory, (JdbcAccountRepository) repository, journal);
                System.out.println("Режим JDBC активен (" + transferService.getClass().getSimpleName() + ")");
                System.out.println("Счетов в БД: " + accountService.findAll().size());
                System.out.println("Операций в журнале: " + journal.findAll().size());
            }
        } finally {
            if (emf != null) {
                emf.close();
            }
        }
    }

    private static void runJpaDemo(
            JpaAccountRepository jpaRepo,
            AccountService accountService,
            JdbcAccountRepository jdbcRepo) {
        AccountNumber accJpa = new AccountNumber("0000000041");

        if (accountService.find(accJpa).isEmpty()) {
            System.out.println("=== Первый запуск (JPA): создание, пополнение и Dirty Checking ===");
            accountService.open(new DebitAccount(accJpa, "Elena", 2000.0));
            accountService.deposit(accJpa, 500.0);
            System.out.println("Баланс через JPA после deposit: " + accountService.find(accJpa).orElseThrow().getBalance());

            jpaRepo.updateBalanceDirtyChecking(accJpa, 3333.0);
            System.out.println("Баланс после Dirty Checking (новое чтение JPA): "
                    + jpaRepo.findById(accJpa).orElseThrow().getBalance());
        } else {
            System.out.println("=== Повторный запуск JVM (JPA): читаем существующий счёт ===");
            System.out.println("JPA find:  " + accountService.find(accJpa).orElseThrow());
        }

        // совместимость обеих реализаций на общей схеме
        System.out.println("JDBC find: " + jdbcRepo.findById(accJpa).orElseThrow());

        // переводы в JPA-режиме явно отключены, чтобы не смешивать JDBC и JPA транзакции
        try {
            transferInMode("jpa");
        } catch (UnsupportedOperationException e) {
            System.out.println("Ограничение JPA-режима: " + e.getMessage());
        }
    }

    private static void transferInMode(String mode) {
        if ("jpa".equals(mode)) {
            throw new UnsupportedOperationException(
                    "Переводы в JPA-режиме отключены; для атомарного перевода и журнала используйте JDBC-режим");
        }
    }

    private static AccountRepository createRepository(
            String mode,
            DbConnectionFactory factory,
            EntityManagerFactory emf) {
        return switch (mode) {
            case "jdbc" -> new JdbcAccountRepository(factory);
            case "jpa" -> new JpaAccountRepository(emf);
            default -> throw new IllegalArgumentException("Неизвестный режим: " + mode);
        };
    }
}