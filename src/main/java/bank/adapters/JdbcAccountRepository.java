package bank.adapters;

import bank.CreditAccount;
import bank.DebitAccount;
import bank.EntityNotFoundException;
import bank.SavingsAccount;
import bank.db.DataAccessException;
import bank.db.DbConnectionFactory;
import bank.domain.AccountNumber;
import bank.domain.BankAccount;
import bank.ports.AccountRepository;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

// 05.12 этап 3 + этап 5: JDBC-реализация AccountRepository с поддержкой работы в едином Connection
public class JdbcAccountRepository implements AccountRepository {

    private final DbConnectionFactory connectionFactory;

    public JdbcAccountRepository(DbConnectionFactory connectionFactory) {
        if (connectionFactory == null) {
            throw new IllegalArgumentException("connectionFactory не может быть null");
        }
        this.connectionFactory = connectionFactory;
    }

    @Override
    public void create(BankAccount account) {
        if (account == null) {
            throw new IllegalArgumentException("Счёт не может быть null");
        }
        AccountParams params = extractParams(account);
        String sql = """
                INSERT INTO accounts (account_number, owner, account_type, balance, minimum_balance, credit_limit, closed)
                VALUES (?, ?, ?, ?, ?, ?, FALSE)
                """;

        try (Connection connection = connectionFactory.getConnection();
             PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, account.getNumber().value());
            ps.setString(2, account.getOwner());
            ps.setString(3, params.type());
            ps.setBigDecimal(4, toMoney(account.getBalance()));
            setNullableMoney(ps, 5, params.minimumBalance());
            setNullableMoney(ps, 6, params.creditLimit());
            ps.executeUpdate();
        } catch (SQLException e) {
            if ("23505".equals(e.getSQLState())) {
                throw new IllegalStateException("Счёт с номером " + account.getNumber().value() + " уже существует", e);
            }
            throw new DataAccessException("Ошибка при создании счёта в БД", e);
        }
    }

    @Override
    public Optional<BankAccount> findById(AccountNumber number) {
        try (Connection connection = connectionFactory.getConnection()) {
            return findById(connection, number);
        } catch (SQLException e) {
            throw new DataAccessException("Ошибка при поиске счёта в БД", e);
        }
    }

    public Optional<BankAccount> findById(Connection connection, AccountNumber number) throws SQLException {
        if (number == null) {
            throw new IllegalArgumentException("Номер счёта не может быть null");
        }
        String sql = """
                SELECT account_number, owner, account_type, balance, minimum_balance, credit_limit
                FROM accounts
                WHERE account_number = ? AND closed = FALSE
                """;

        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, number.value());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(mapRow(rs));
                }
                return Optional.empty();
            }
        }
    }

    @Override
    public List<BankAccount> findAll() {
        String sql = """
                SELECT account_number, owner, account_type, balance, minimum_balance, credit_limit
                FROM accounts
                WHERE closed = FALSE
                ORDER BY id
                """;

        List<BankAccount> result = new ArrayList<>();
        try (Connection connection = connectionFactory.getConnection();
             PreparedStatement ps = connection.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                result.add(mapRow(rs));
            }
            return result;
        } catch (SQLException e) {
            throw new DataAccessException("Ошибка при получении списка счетов из БД", e);
        }
    }

    @Override
    public void update(BankAccount account) {
        try (Connection connection = connectionFactory.getConnection()) {
            update(connection, account);
        } catch (SQLException e) {
            throw new DataAccessException("Ошибка при обновлении счёта в БД", e);
        }
    }

    public void update(Connection connection, BankAccount account) throws SQLException {
        if (account == null) {
            throw new IllegalArgumentException("Счёт не может быть null");
        }
        AccountParams params = extractParams(account);
        String sql = """
                UPDATE accounts
                SET owner = ?, account_type = ?, balance = ?, minimum_balance = ?, credit_limit = ?
                WHERE account_number = ? AND closed = FALSE
                """;

        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, account.getOwner());
            ps.setString(2, params.type());
            ps.setBigDecimal(3, toMoney(account.getBalance()));
            setNullableMoney(ps, 4, params.minimumBalance());
            setNullableMoney(ps, 5, params.creditLimit());
            ps.setString(6, account.getNumber().value());

            int updated = ps.executeUpdate();
            if (updated != 1) {
                if (isClosed(connection, account.getNumber())) {
                    throw new IllegalStateException("Счёт закрыт: " + account.getNumber().value());
                }
                throw new EntityNotFoundException("Счёт не найден: " + account.getNumber().value());
            }
        }
    }

    @Override
    public boolean close(AccountNumber number) {
        if (number == null) {
            throw new IllegalArgumentException("Номер счёта не может быть null");
        }
        String sql = "UPDATE accounts SET closed = TRUE WHERE account_number = ? AND closed = FALSE";

        try (Connection connection = connectionFactory.getConnection();
             PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, number.value());
            return ps.executeUpdate() > 0;
        } catch (SQLException e) {
            throw new DataAccessException("Ошибка при закрытии счёта в БД", e);
        }
    }

    @Override
    public boolean isClosed(AccountNumber number) {
        try (Connection connection = connectionFactory.getConnection()) {
            return isClosed(connection, number);
        } catch (SQLException e) {
            throw new DataAccessException("Ошибка при проверке статуса счёта в БД", e);
        }
    }

    public boolean isClosed(Connection connection, AccountNumber number) throws SQLException {
        if (number == null) {
            throw new IllegalArgumentException("Номер счёта не может быть null");
        }
        String sql = "SELECT closed FROM accounts WHERE account_number = ?";

        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, number.value());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getBoolean("closed");
            }
        }
    }

    private BankAccount mapRow(ResultSet rs) throws SQLException {
        AccountNumber number = new AccountNumber(rs.getString("account_number"));
        String owner = rs.getString("owner");
        String type = rs.getString("account_type");
        double balance = rs.getBigDecimal("balance").doubleValue();

        return switch (type) {
            case "DEBIT" -> new DebitAccount(number, owner, balance);
            case "SAVINGS" -> {
                BigDecimal min = rs.getBigDecimal("minimum_balance");
                yield new SavingsAccount(number.value(), owner, balance, min.doubleValue());
            }
            case "CREDIT" -> {
                BigDecimal limit = rs.getBigDecimal("credit_limit");
                double limitVal = limit.doubleValue();
                if (balance >= 0) {
                    yield new CreditAccount(number.value(), owner, balance, limitVal);
                }
                CreditAccount credit = new CreditAccount(number.value(), owner, 0.0, limitVal);
                credit.withdraw(-balance);
                yield credit;
            }
            default -> throw new IllegalStateException("Неизвестный тип счёта в БД: " + type);
        };
    }

    private AccountParams extractParams(BankAccount account) {
        if (account instanceof DebitAccount) {
            return new AccountParams("DEBIT", null, null);
        }
        if (account instanceof SavingsAccount savings) {
            return new AccountParams("SAVINGS", toMoney(savings.getMinimumBalance()), null);
        }
        if (account instanceof CreditAccount credit) {
            return new AccountParams("CREDIT", null, toMoney(credit.getCreditLimit()));
        }
        throw new IllegalArgumentException("Неподдерживаемый тип счёта: " + account.getClass().getSimpleName());
    }

    private BigDecimal toMoney(double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP);
    }

    private void setNullableMoney(PreparedStatement ps, int index, BigDecimal value) throws SQLException {
        if (value == null) {
            ps.setNull(index, Types.NUMERIC);
        } else {
            ps.setBigDecimal(index, value);
        }
    }

    private record AccountParams(String type, BigDecimal minimumBalance, BigDecimal creditLimit) {
    }
}