package bank.application;

import bank.EntityNotFoundException;
import bank.InsufficientFundsException;
import bank.Repository;
import bank.TransactionType;
import bank.adapters.JdbcAccountRepository;
import bank.adapters.JdbcTransactionJournal;
import bank.db.DataAccessException;
import bank.db.DbConnectionFactory;
import bank.domain.AccountNumber;
import bank.domain.BankAccount;
import bank.ports.AccountRepository;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

/*
07.11 этап 2: сервис отвечает только за управление счетами (SRP).
05.12 этап 4 + этап 6: работа через AccountRepository и запись DEPOSIT/WITHDRAWAL в PostgreSQL-журнал.
 */
public class AccountService {

    private final AccountRepository accounts;
    private final DbConnectionFactory connectionFactory;
    private final JdbcAccountRepository jdbcAccounts;
    private final JdbcTransactionJournal jdbcJournal;

    public AccountService(AccountRepository accounts) {
        if (accounts == null) {
            throw new IllegalArgumentException("счета null");
        }
        this.accounts = accounts;
        this.connectionFactory = null;
        this.jdbcAccounts = null;
        this.jdbcJournal = null;
    }

    public AccountService(
            DbConnectionFactory connectionFactory,
            JdbcAccountRepository jdbcAccounts,
            JdbcTransactionJournal jdbcJournal) {
        if (connectionFactory == null || jdbcAccounts == null || jdbcJournal == null) {
            throw new IllegalArgumentException("зависимости БД не могут быть null");
        }
        this.accounts = jdbcAccounts;
        this.connectionFactory = connectionFactory;
        this.jdbcAccounts = jdbcAccounts;
        this.jdbcJournal = jdbcJournal;
    }

    // старый конструктор оставляем, чтобы не ломать существующие тесты
    public AccountService(Repository<AccountNumber, BankAccount> legacyRepository) {
        if (legacyRepository == null) {
            throw new IllegalArgumentException("счета null");
        }
        this.accounts = new LegacyRepositoryAdapter(legacyRepository);
        this.connectionFactory = null;
        this.jdbcAccounts = null;
        this.jdbcJournal = null;
    }

    public void open(BankAccount account) {
        if (account == null) {
            throw new IllegalArgumentException("счёт null");
        }
        accounts.create(account);
    }

    public Optional<BankAccount> find(AccountNumber number) {
        return accounts.findById(number);
    }

    public List<BankAccount> findAll() {
        return accounts.findAll();
    }

    public void deposit(AccountNumber number, double amount) {
        if (connectionFactory != null && jdbcAccounts != null && jdbcJournal != null) {
            executeDbOperation(number, amount, TransactionType.DEPOSIT);
            return;
        }
        BankAccount account = requireActiveAccount(number);
        account.deposit(amount);
        accounts.update(account);
    }

    public void withdraw(AccountNumber number, double amount) {
        if (connectionFactory != null && jdbcAccounts != null && jdbcJournal != null) {
            executeDbOperation(number, amount, TransactionType.WITHDRAWAL);
            return;
        }
        BankAccount account = requireActiveAccount(number);
        account.withdraw(amount);
        accounts.update(account);
    }

    public boolean close(AccountNumber number) {
        return accounts.close(number);
    }

    public boolean isClosed(AccountNumber number) {
        return accounts.isClosed(number);
    }

    private void executeDbOperation(AccountNumber number, double amount, TransactionType opType) {
        if (number == null) {
            throw new IllegalArgumentException("номер счёта null");
        }
        if (amount <= 0) {
            throw new IllegalArgumentException("Amount must be positive");
        }

        try (Connection connection = connectionFactory.getConnection()) {
            boolean previousAutoCommit = connection.getAutoCommit();
            connection.setAutoCommit(false);
            boolean journalStep = false;
            try {
                if (jdbcAccounts.isClosed(connection, number)) {
                    throw new IllegalStateException("Счёт закрыт: " + number.value());
                }
                BankAccount account = jdbcAccounts.findById(connection, number)
                        .orElseThrow(() -> new EntityNotFoundException("Счёт не найден: " + number.value()));

                if (opType == TransactionType.DEPOSIT) {
                    account.deposit(amount);
                    jdbcAccounts.update(connection, account);
                    journalStep = true;
                    jdbcJournal.recordDeposit(connection, number, amount);
                } else {
                    account.withdraw(amount);
                    jdbcAccounts.update(connection, account);
                    journalStep = true;
                    jdbcJournal.recordWithdrawal(connection, number, amount);
                }

                connection.commit();
            } catch (InsufficientFundsException | EntityNotFoundException | IllegalStateException e) {
                rollbackQuietly(connection, e);
                if (!journalStep) {
                    recordRejectedSafely(opType, number, amount, e);
                }
                throw e;
            } catch (RuntimeException e) {
                rollbackQuietly(connection, e);
                throw e;
            } catch (SQLException e) {
                rollbackQuietly(connection, e);
                throw new DataAccessException("Ошибка операции в БД", e);
            } finally {
                restoreAutoCommitQuietly(connection, previousAutoCommit);
            }
        } catch (SQLException e) {
            throw new DataAccessException("Ошибка подключения при операции со счётом", e);
        }
    }

    private void recordRejectedSafely(TransactionType opType, AccountNumber number, double amount, RuntimeException cause) {
        AccountNumber from = opType == TransactionType.WITHDRAWAL ? number : null;
        AccountNumber to = opType == TransactionType.DEPOSIT ? number : null;
        try {
            jdbcJournal.recordRejected(opType, from, to, amount, 0.0, cause.getMessage());
        } catch (RuntimeException journalEx) {
            cause.addSuppressed(journalEx);
        }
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

    private BankAccount requireActiveAccount(AccountNumber number) {
        if (number == null) {
            throw new IllegalArgumentException("номер счёта null");
        }
        if (accounts.isClosed(number)) {
            throw new IllegalStateException("Счёт закрыт: " + number.value());
        }
        return accounts.findById(number)
                .orElseThrow(() -> new EntityNotFoundException("Счёт не найден: " + number.value()));
    }

    private record LegacyRepositoryAdapter(Repository<AccountNumber, BankAccount> repo) implements AccountRepository {
        @Override
        public void create(BankAccount account) {
            repo.save(account);
        }

        @Override
        public Optional<BankAccount> findById(AccountNumber number) {
            return Optional.ofNullable(repo.findById(number));
        }

        @Override
        public List<BankAccount> findAll() {
            return repo.findAll();
        }

        @Override
        public void update(BankAccount account) {
            repo.save(account);
        }

        @Override
        public boolean close(AccountNumber number) {
            return repo.deleteById(number);
        }

        @Override
        public boolean isClosed(AccountNumber number) {
            return false;
        }
    }
}