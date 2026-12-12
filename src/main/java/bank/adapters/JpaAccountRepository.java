package bank.adapters;

import bank.CreditAccount;
import bank.DebitAccount;
import bank.EntityNotFoundException;
import bank.SavingsAccount;
import bank.domain.AccountNumber;
import bank.domain.BankAccount;
import bank.jpa.AccountEntity;
import bank.ports.AccountRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.EntityTransaction;
import jakarta.persistence.NoResultException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

// 05.12 этап 7: JPA-реализация AccountRepository с отдельным EntityManager на операцию
public class JpaAccountRepository implements AccountRepository {

    private final EntityManagerFactory emf;

    public JpaAccountRepository(EntityManagerFactory emf) {
        if (emf == null) {
            throw new IllegalArgumentException("EntityManagerFactory не может быть null");
        }
        this.emf = emf;
    }

    @Override
    public void create(BankAccount account) {
        if (account == null) {
            throw new IllegalArgumentException("Счёт не может быть null");
        }
        EntityManager em = emf.createEntityManager();
        EntityTransaction tx = em.getTransaction();
        try {
            tx.begin();
            em.persist(toEntity(account));
            tx.commit();
        } catch (RuntimeException e) {
            rollbackQuietly(tx, e);
            if (isUniqueViolation(e)) {
                throw new IllegalStateException("Счёт с номером " + account.getNumber().value() + " уже существует", e);
            }
            throw e;
        } finally {
            em.close();
        }
    }

    @Override
    public Optional<BankAccount> findById(AccountNumber number) {
        if (number == null) {
            throw new IllegalArgumentException("Номер счёта не может быть null");
        }
        EntityManager em = emf.createEntityManager();
        try {
            List<AccountEntity> rows = em.createQuery(
                            "SELECT a FROM AccountEntity a WHERE a.accountNumber = :num AND a.closed = false",
                            AccountEntity.class)
                    .setParameter("num", number.value())
                    .getResultList();
            if (rows.isEmpty()) {
                return Optional.empty();
            }
            return Optional.of(toDomain(rows.get(0)));
        } finally {
            em.close();
        }
    }

    @Override
    public List<BankAccount> findAll() {
        EntityManager em = emf.createEntityManager();
        try {
            return em.createQuery(
                            "SELECT a FROM AccountEntity a WHERE a.closed = false ORDER BY a.id",
                            AccountEntity.class)
                    .getResultList()
                    .stream()
                    .map(this::toDomain)
                    .toList();
        } finally {
            em.close();
        }
    }

    @Override
    public void update(BankAccount account) {
        if (account == null) {
            throw new IllegalArgumentException("Счёт не может быть null");
        }
        EntityManager em = emf.createEntityManager();
        EntityTransaction tx = em.getTransaction();
        try {
            tx.begin();
            AccountEntity entity = findEntityByNumber(em, account.getNumber());
            if (entity == null) {
                throw new EntityNotFoundException("Счёт не найден: " + account.getNumber().value());
            }
            if (entity.isClosed()) {
                throw new IllegalStateException("Счёт закрыт: " + account.getNumber().value());
            }

            AccountEntity fresh = toEntity(account);
            entity.setOwner(fresh.getOwner());
            entity.setAccountType(fresh.getAccountType());
            entity.setBalance(fresh.getBalance());
            entity.setMinimumBalance(fresh.getMinimumBalance());
            entity.setCreditLimit(fresh.getCreditLimit());
            // Dirty Checking: Hibernate сам выполнит UPDATE на commit()
            tx.commit();
        } catch (RuntimeException e) {
            rollbackQuietly(tx, e);
            throw e;
        } finally {
            em.close();
        }
    }

    @Override
    public boolean close(AccountNumber number) {
        if (number == null) {
            throw new IllegalArgumentException("Номер счёта не может быть null");
        }
        EntityManager em = emf.createEntityManager();
        EntityTransaction tx = em.getTransaction();
        try {
            tx.begin();
            AccountEntity entity = findEntityByNumber(em, number);
            if (entity == null || entity.isClosed()) {
                tx.commit();
                return false;
            }
            entity.setClosed(true);
            tx.commit();
            return true;
        } catch (RuntimeException e) {
            rollbackQuietly(tx, e);
            throw e;
        } finally {
            em.close();
        }
    }

    @Override
    public boolean isClosed(AccountNumber number) {
        if (number == null) {
            throw new IllegalArgumentException("Номер счёта не может быть null");
        }
        EntityManager em = emf.createEntityManager();
        try {
            List<Boolean> rows = em.createQuery(
                            "SELECT a.closed FROM AccountEntity a WHERE a.accountNumber = :num",
                            Boolean.class)
                    .setParameter("num", number.value())
                    .getResultList();
            return !rows.isEmpty() && Boolean.TRUE.equals(rows.get(0));
        } finally {
            em.close();
        }
    }

    // демонстрация Dirty Checking: меняем managed-сущность в транзакции без явного UPDATE/merge
    public void updateBalanceDirtyChecking(AccountNumber number, double newBalance) {
        EntityManager em = emf.createEntityManager();
        EntityTransaction tx = em.getTransaction();
        try {
            tx.begin();
            AccountEntity entity = em.createQuery(
                            "SELECT a FROM AccountEntity a WHERE a.accountNumber = :num AND a.closed = false",
                            AccountEntity.class)
                    .setParameter("num", number.value())
                    .getSingleResult();
            entity.setBalance(toMoney(newBalance));
            tx.commit();
        } catch (NoResultException e) {
            rollbackQuietly(tx, e);
            throw new EntityNotFoundException("Активный счёт не найден: " + number.value());
        } catch (RuntimeException e) {
            rollbackQuietly(tx, e);
            throw e;
        } finally {
            em.close();
        }
    }

    private AccountEntity findEntityByNumber(EntityManager em, AccountNumber number) {
        List<AccountEntity> rows = em.createQuery(
                        "SELECT a FROM AccountEntity a WHERE a.accountNumber = :num",
                        AccountEntity.class)
                .setParameter("num", number.value())
                .getResultList();
        return rows.isEmpty() ? null : rows.get(0);
    }

    private AccountEntity toEntity(BankAccount account) {
        BigDecimal balance = toMoney(account.getBalance());
        if (account instanceof DebitAccount) {
            return new AccountEntity(account.getNumber().value(), account.getOwner(), "DEBIT", balance, null, null, false);
        }
        if (account instanceof SavingsAccount savings) {
            return new AccountEntity(
                    account.getNumber().value(), account.getOwner(), "SAVINGS",
                    balance, toMoney(savings.getMinimumBalance()), null, false);
        }
        if (account instanceof CreditAccount credit) {
            return new AccountEntity(
                    account.getNumber().value(), account.getOwner(), "CREDIT",
                    balance, null, toMoney(credit.getCreditLimit()), false);
        }
        throw new IllegalArgumentException("Неподдерживаемый тип счёта: " + account.getClass().getSimpleName());
    }

    private BankAccount toDomain(AccountEntity entity) {
        AccountNumber number = new AccountNumber(entity.getAccountNumber());
        String owner = entity.getOwner();
        double balance = entity.getBalance().doubleValue();

        return switch (entity.getAccountType()) {
            case "DEBIT" -> new DebitAccount(number, owner, balance);
            case "SAVINGS" -> new SavingsAccount(
                    number.value(), owner, balance, entity.getMinimumBalance().doubleValue());
            case "CREDIT" -> {
                double limitVal = entity.getCreditLimit().doubleValue();
                if (balance >= 0) {
                    yield new CreditAccount(number.value(), owner, balance, limitVal);
                }
                CreditAccount credit = new CreditAccount(number.value(), owner, 0.0, limitVal);
                credit.withdraw(-balance);
                yield credit;
            }
            default -> throw new IllegalStateException("Неизвестный тип счёта в БД: " + entity.getAccountType());
        };
    }

    private BigDecimal toMoney(double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP);
    }

    private void rollbackQuietly(EntityTransaction tx, Throwable primary) {
        if (tx.isActive()) {
            try {
                tx.rollback();
            } catch (RuntimeException rollbackEx) {
                primary.addSuppressed(rollbackEx);
            }
        }
    }

    private boolean isUniqueViolation(Throwable error) {
        Throwable cur = error;
        while (cur != null) {
            if (cur instanceof SQLException sqlEx && "23505".equals(sqlEx.getSQLState())) {
                return true;
            }
            cur = cur.getCause();
        }
        return false;
    }
}