package bank.adapters;

import bank.TransactionStatus;
import bank.TransactionType;
import bank.db.DataAccessException;
import bank.db.DbConnectionFactory;
import bank.domain.AccountNumber;
import bank.domain.BankOperation;
import bank.domain.Transaction;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

// 05.12 этап 6: JDBC-журнал операций в PostgreSQL
public class JdbcTransactionJournal {

    private final DbConnectionFactory connectionFactory;
    private final Runnable beforeSuccessInsertHook;

    public JdbcTransactionJournal(DbConnectionFactory connectionFactory) {
        this(connectionFactory, () -> {});
    }

    // конструктор для имитации ошибки записи журнала (проверка rollback)
    public JdbcTransactionJournal(DbConnectionFactory connectionFactory, Runnable beforeSuccessInsertHook) {
        if (connectionFactory == null) {
            throw new IllegalArgumentException("connectionFactory не может быть null");
        }
        this.connectionFactory = connectionFactory;
        this.beforeSuccessInsertHook = beforeSuccessInsertHook != null ? beforeSuccessInsertHook : () -> {};
    }

    public BankOperation recordDeposit(Connection connection, AccountNumber to, double amount) throws SQLException {
        return insert(connection, TransactionType.DEPOSIT, null, to, amount, 0.0, TransactionStatus.SUCCESS, null);
    }

    public BankOperation recordWithdrawal(Connection connection, AccountNumber from, double amount) throws SQLException {
        return insert(connection, TransactionType.WITHDRAWAL, from, null, amount, 0.0, TransactionStatus.SUCCESS, null);
    }

    public BankOperation recordTransfer(
            Connection connection,
            AccountNumber from,
            AccountNumber to,
            double amount,
            double commission) throws SQLException {
        return insert(connection, TransactionType.TRANSFER, from, to, amount, commission, TransactionStatus.SUCCESS, null);
    }

    // отказы пишутся отдельным соединением после отката основной транзакции
    public void recordRejected(
            TransactionType type,
            AccountNumber from,
            AccountNumber to,
            double amount,
            double commission,
            String errorMessage) {
        if (amount <= 0) {
            return;
        }
        try (Connection connection = connectionFactory.getConnection()) {
            insert(connection, type, from, to, amount, commission, TransactionStatus.REJECTED, errorMessage);
        } catch (SQLException e) {
            throw new DataAccessException("Ошибка при записи отказа в журнал БД", e);
        }
    }

    public List<BankOperation> findAll() {
        String sql = """
                SELECT t.id, t.operation_type,
                       fa.account_number AS from_number,
                       ta.account_number AS to_number,
                       t.amount, t.commission, t.status, t.error_message, t.created_at
                FROM transactions t
                LEFT JOIN accounts fa ON t.from_account_id = fa.id
                LEFT JOIN accounts ta ON t.to_account_id = ta.id
                ORDER BY t.created_at, t.id
                """;
        return queryOperations(sql, ps -> {});
    }

    public List<BankOperation> findSuccessful() {
        String sql = """
                SELECT t.id, t.operation_type,
                       fa.account_number AS from_number,
                       ta.account_number AS to_number,
                       t.amount, t.commission, t.status, t.error_message, t.created_at
                FROM transactions t
                LEFT JOIN accounts fa ON t.from_account_id = fa.id
                LEFT JOIN accounts ta ON t.to_account_id = ta.id
                WHERE t.status = 'SUCCESS'
                ORDER BY t.created_at, t.id
                """;
        return queryOperations(sql, ps -> {});
    }

    public List<BankOperation> findByAccount(AccountNumber number) {
        if (number == null) {
            throw new IllegalArgumentException("Номер счёта не может быть null");
        }
        String sql = """
                SELECT t.id, t.operation_type,
                       fa.account_number AS from_number,
                       ta.account_number AS to_number,
                       t.amount, t.commission, t.status, t.error_message, t.created_at
                FROM transactions t
                LEFT JOIN accounts fa ON t.from_account_id = fa.id
                LEFT JOIN accounts ta ON t.to_account_id = ta.id
                WHERE fa.account_number = ? OR ta.account_number = ?
                ORDER BY t.created_at, t.id
                """;
        return queryOperations(sql, ps -> {
            ps.setString(1, number.value());
            ps.setString(2, number.value());
        });
    }

    public List<Transaction> findAllAsTransactions() {
        return findAll().stream()
                .map(op -> op.toTransaction(null))
                .toList();
    }

    public double totalSuccessfulAmount() {
        String sql = "SELECT COALESCE(SUM(amount), 0) FROM transactions WHERE status = 'SUCCESS'";
        try (Connection connection = connectionFactory.getConnection();
             PreparedStatement ps = connection.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            rs.next();
            return rs.getBigDecimal(1).doubleValue();
        } catch (SQLException e) {
            throw new DataAccessException("Ошибка при подсчёте суммы операций в БД", e);
        }
    }

    private BankOperation insert(
            Connection connection,
            TransactionType type,
            AccountNumber from,
            AccountNumber to,
            double amount,
            double commission,
            TransactionStatus status,
            String errorMessage) throws SQLException {
        if (status == TransactionStatus.SUCCESS) {
            beforeSuccessInsertHook.run();
        }

        Long fromId = from != null ? findAccountId(connection, from) : null;
        Long toId = to != null ? findAccountId(connection, to) : null;

        String sql = """
                INSERT INTO transactions (operation_type, from_account_id, to_account_id, amount, commission, status, error_message)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                RETURNING id, created_at
                """;

        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, type.name());
            setNullableLong(ps, 2, fromId);
            setNullableLong(ps, 3, toId);
            ps.setBigDecimal(4, toMoney(amount));
            ps.setBigDecimal(5, toMoney(commission));
            ps.setString(6, status.name());
            if (errorMessage == null) {
                ps.setNull(7, Types.VARCHAR);
            } else {
                String trimmed = errorMessage.length() > 500 ? errorMessage.substring(0, 500) : errorMessage;
                ps.setString(7, trimmed);
            }

            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                long id = rs.getLong("id");
                Timestamp ts = rs.getTimestamp("created_at");
                Instant createdAt = ts != null ? ts.toInstant() : null;
                return new BankOperation(id, type, from, to, amount, commission, status, errorMessage, createdAt);
            }
        }
    }

    private Long findAccountId(Connection connection, AccountNumber number) throws SQLException {
        String sql = "SELECT id FROM accounts WHERE account_number = ?";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, number.value());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong("id") : null;
            }
        }
    }

    private List<BankOperation> queryOperations(String sql, StatementBinder binder) {
        List<BankOperation> result = new ArrayList<>();
        try (Connection connection = connectionFactory.getConnection();
             PreparedStatement ps = connection.prepareStatement(sql)) {
            binder.bind(ps);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(mapRow(rs));
                }
            }
            return result;
        } catch (SQLException e) {
            throw new DataAccessException("Ошибка при чтении журнала операций из БД", e);
        }
    }

    private BankOperation mapRow(ResultSet rs) throws SQLException {
        String fromRaw = rs.getString("from_number");
        String toRaw = rs.getString("to_number");
        Timestamp ts = rs.getTimestamp("created_at");

        return new BankOperation(
                rs.getLong("id"),
                TransactionType.valueOf(rs.getString("operation_type")),
                fromRaw != null ? new AccountNumber(fromRaw) : null,
                toRaw != null ? new AccountNumber(toRaw) : null,
                rs.getBigDecimal("amount").doubleValue(),
                rs.getBigDecimal("commission").doubleValue(),
                TransactionStatus.valueOf(rs.getString("status")),
                rs.getString("error_message"),
                ts != null ? ts.toInstant() : null
        );
    }

    private BigDecimal toMoney(double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP);
    }

    private void setNullableLong(PreparedStatement ps, int index, Long value) throws SQLException {
        if (value == null) {
            ps.setNull(index, Types.BIGINT);
        } else {
            ps.setLong(index, value);
        }
    }

    @FunctionalInterface
    private interface StatementBinder {
        void bind(PreparedStatement ps) throws SQLException;
    }
}