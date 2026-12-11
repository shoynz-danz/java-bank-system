package bank;

import bank.adapters.JdbcAccountRepository;
import bank.adapters.JdbcTransactionJournal;
import bank.db.DataAccessException;
import bank.db.DbConnectionFactory;
import bank.domain.AccountNumber;
import bank.domain.BankAccount;
import bank.domain.CommissionPolicy;
import bank.domain.Transaction;
import bank.ports.NotificationService;

import java.sql.Connection;
import java.sql.SQLException;

@Audited
public class TransferService {

    // максимальная сумма одного перевода
    private static final double TRANSFER_LIMIT = 50_000;

    private final CommissionPolicy commissionPolicy;
    private final NotificationService notificationService;
    private final BlockedAccountRegistry blockedAccounts;
    // журнал может быть null, тогда просто не пишем
    private final TransactionJournal journal;
    private final DbConnectionFactory connectionFactory;
    private final JdbcAccountRepository jdbcAccountRepository;
    private final JdbcTransactionJournal jdbcJournal;
    private final Runnable afterWithdrawHook;

    public TransferService(CommissionPolicy commissionPolicy, NotificationService notificationService) {
        this(commissionPolicy, notificationService, new BlockedAccountRegistry(), null);
    }

    public TransferService(
            CommissionPolicy commissionPolicy,
            NotificationService notificationService,
            BlockedAccountRegistry blockedAccounts) {
        this(commissionPolicy, notificationService, blockedAccounts, null);
    }

    public TransferService(
            CommissionPolicy commissionPolicy,
            NotificationService notificationService,
            BlockedAccountRegistry blockedAccounts,
            TransactionJournal journal) {
        this(commissionPolicy, notificationService, blockedAccounts, journal, null, null, null, () -> {});
    }

    // 05.12 этап 5: конструктор для транзакционных переводов через PostgreSQL
    public TransferService(
            CommissionPolicy commissionPolicy,
            NotificationService notificationService,
            DbConnectionFactory connectionFactory,
            JdbcAccountRepository jdbcAccountRepository) {
        this(commissionPolicy, notificationService, new BlockedAccountRegistry(), null,
                connectionFactory, jdbcAccountRepository, null, () -> {});
    }

    // 05.12 этап 6: транзакционный перевод с записью в PostgreSQL-журнал
    public TransferService(
            CommissionPolicy commissionPolicy,
            NotificationService notificationService,
            DbConnectionFactory connectionFactory,
            JdbcAccountRepository jdbcAccountRepository,
            JdbcTransactionJournal jdbcJournal) {
        this(commissionPolicy, notificationService, new BlockedAccountRegistry(), null,
                connectionFactory, jdbcAccountRepository, jdbcJournal, () -> {});
    }

    // 05.12 этап 5: конструктор с управляемой точкой сбоя после списания
    public TransferService(
            CommissionPolicy commissionPolicy,
            NotificationService notificationService,
            BlockedAccountRegistry blockedAccounts,
            TransactionJournal journal,
            DbConnectionFactory connectionFactory,
            JdbcAccountRepository jdbcAccountRepository,
            Runnable afterWithdrawHook) {
        this(commissionPolicy, notificationService, blockedAccounts, journal,
                connectionFactory, jdbcAccountRepository, null, afterWithdrawHook);
    }

    public TransferService(
            CommissionPolicy commissionPolicy,
            NotificationService notificationService,
            BlockedAccountRegistry blockedAccounts,
            TransactionJournal journal,
            DbConnectionFactory connectionFactory,
            JdbcAccountRepository jdbcAccountRepository,
            JdbcTransactionJournal jdbcJournal,
            Runnable afterWithdrawHook) {
        this.commissionPolicy = commissionPolicy;
        this.notificationService = notificationService;
        this.blockedAccounts = blockedAccounts;
        this.journal = journal;
        this.connectionFactory = connectionFactory;
        this.jdbcAccountRepository = jdbcAccountRepository;
        this.jdbcJournal = jdbcJournal;
        this.afterWithdrawHook = afterWithdrawHook != null ? afterWithdrawHook : () -> {};
    }

    public void transfer(BankAccount from, BankAccount to, double amount) {
        if (amount <= 0) {
            throw new IllegalArgumentException("Amount must be positive");
        }
        if (from == null || to == null) {
            throw new IllegalArgumentException("Accounts must not be null");
        }
        validateTransferRequest(from.getNumber(), to.getNumber(), amount);

        // 21.11 этап 6: единый глобальный порядок блокировок по номеру счёта (устранение deadlock)
        BankAccount first;
        BankAccount second;
        if (from.getNumber().value().compareTo(to.getNumber().value()) < 0) {
            first = from;
            second = to;
        } else {
            first = to;
            second = from;
        }

        double commission = commissionPolicy.calculate(amount);
        synchronized (first) {
            synchronized (second) {
                from.withdraw(amount + commission);
                to.deposit(amount);
            }
        }

        recordJournalAndNotify(from.getNumber(), amount);
    }

    // 05.12 этап 5 + этап 6: атомарный перевод и запись журнала в одной транзакции PostgreSQL
    public void transfer(AccountNumber fromNumber, AccountNumber toNumber, double amount) {
        if (connectionFactory == null || jdbcAccountRepository == null) {
            throw new IllegalStateException("Транзакционный режим БД не настроен");
        }
        try {
            validateTransferRequest(fromNumber, toNumber, amount);
        } catch (TransferLimitExceededException | IllegalStateException e) {
            if (jdbcJournal != null && amount > 0) {
                recordRejectedSafely(fromNumber, toNumber, amount, 0.0, e);
            }
            throw e;
        }

        double commission = commissionPolicy.calculate(amount);

        try (Connection connection = connectionFactory.getConnection()) {
            boolean previousAutoCommit = connection.getAutoCommit();
            connection.setAutoCommit(false);
            boolean journalStep = false;
            try {
                if (jdbcAccountRepository.isClosed(connection, fromNumber)) {
                    throw new IllegalStateException("Счёт отправителя закрыт: " + fromNumber.value());
                }
                if (jdbcAccountRepository.isClosed(connection, toNumber)) {
                    throw new IllegalStateException("Счёт получателя закрыт: " + toNumber.value());
                }

                BankAccount from = jdbcAccountRepository.findById(connection, fromNumber)
                        .orElseThrow(() -> new EntityNotFoundException("Счёт не найден: " + fromNumber.value()));
                BankAccount to = jdbcAccountRepository.findById(connection, toNumber)
                        .orElseThrow(() -> new EntityNotFoundException("Счёт не найден: " + toNumber.value()));

                from.withdraw(amount + commission);
                jdbcAccountRepository.update(connection, from);

                // управляемая точка имитации сбоя после списания, до зачисления
                afterWithdrawHook.run();

                to.deposit(amount);
                jdbcAccountRepository.update(connection, to);

                if (jdbcJournal != null) {
                    journalStep = true;
                    jdbcJournal.recordTransfer(connection, fromNumber, toNumber, amount, commission);
                }

                connection.commit();
            } catch (InsufficientFundsException | EntityNotFoundException | IllegalStateException e) {
                rollbackQuietly(connection, e);
                // технические ошибки записи журнала не пишем как бизнес-отказ
                if (!journalStep && jdbcJournal != null) {
                    recordRejectedSafely(fromNumber, toNumber, amount, commission, e);
                }
                throw e;
            } catch (RuntimeException e) {
                rollbackQuietly(connection, e);
                throw e;
            } catch (SQLException e) {
                rollbackQuietly(connection, e);
                throw new DataAccessException("Ошибка транзакции перевода в БД", e);
            } finally {
                restoreAutoCommitQuietly(connection, previousAutoCommit);
            }
        } catch (SQLException e) {
            throw new DataAccessException("Ошибка подключения при переводе в БД", e);
        }

        recordJournalAndNotify(fromNumber, amount);
    }

    private void validateTransferRequest(AccountNumber fromNumber, AccountNumber toNumber, double amount) {
        if (amount <= 0) {
            throw new IllegalArgumentException("Amount must be positive");
        }
        if (fromNumber == null || toNumber == null) {
            throw new IllegalArgumentException("Accounts must not be null");
        }
        if (fromNumber.equals(toNumber)) {
            throw new IllegalArgumentException("Cannot transfer to the same account");
        }
        if (blockedAccounts.isBlocked(fromNumber)) {
            throw new IllegalStateException("Source account is blocked");
        }
        if (amount > TRANSFER_LIMIT) {
            throw new TransferLimitExceededException("Transfer limit exceeded");
        }
    }

    private void recordRejectedSafely(
            AccountNumber fromNumber,
            AccountNumber toNumber,
            double amount,
            double commission,
            RuntimeException cause) {
        try {
            jdbcJournal.recordRejected(TransactionType.TRANSFER, fromNumber, toNumber, amount, commission, cause.getMessage());
        } catch (RuntimeException journalEx) {
            cause.addSuppressed(journalEx);
        }
    }

    private void recordJournalAndNotify(AccountNumber fromNumber, double amount) {
        if (journal != null) {
            journal.add(new Transaction(
                    null,
                    TransactionType.TRANSFER,
                    fromNumber,
                    amount,
                    TransactionStatus.SUCCESS
            ));
        }
        notificationService.notify("Transfer " + amount + " completed");
    }

    private void rollbackQuietly(Connection connection, Throwable primary) {
        try {
            connection.rollback();
        } catch (SQLException rollbackEx) {
            primary.addSuppressed(rollbackEx);
        }
    }

    private void restoreAutoCommitQuietly(Connection connection, boolean previousAutoCommit) {
        try {
            connection.setAutoCommit(previousAutoCommit);
        } catch (SQLException ignored) {
        }
    }
}