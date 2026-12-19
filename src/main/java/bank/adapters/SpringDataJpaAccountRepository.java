package bank.adapters;

import bank.CreditAccount;
import bank.DebitAccount;
import bank.EntityNotFoundException;
import bank.SavingsAccount;
import bank.domain.AccountNumber;
import bank.domain.BankAccount;
import bank.jpa.AccountEntity;
import bank.jpa.SpringDataAccountJpaRepository;
import bank.ports.AccountRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Optional;

// 12.12 этап 4: адаптер Spring Data JPA под контракт AccountRepository
public class SpringDataJpaAccountRepository implements AccountRepository {

    private final SpringDataAccountJpaRepository jpa;

    public SpringDataJpaAccountRepository(SpringDataAccountJpaRepository jpa) {
        if (jpa == null) {
            throw new IllegalArgumentException("SpringDataAccountJpaRepository не может быть null");
        }
        this.jpa = jpa;
    }

    @Override
    @Transactional
    public void create(BankAccount account) {
        if (account == null) {
            throw new IllegalArgumentException("Счёт не может быть null");
        }
        if (jpa.findByAccountNumber(account.getNumber().value()).isPresent()) {
            throw new IllegalStateException("Счёт с номером " + account.getNumber().value() + " уже существует");
        }
        try {
            jpa.saveAndFlush(toEntity(account));
        } catch (DataIntegrityViolationException e) {
            throw new IllegalStateException("Счёт с номером " + account.getNumber().value() + " уже существует", e);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<BankAccount> findById(AccountNumber number) {
        if (number == null) {
            throw new IllegalArgumentException("Номер счёта не может быть null");
        }
        return jpa.findByAccountNumberAndClosedFalse(number.value())
                .map(SpringDataJpaAccountRepository::toDomain);
    }

    @Override
    @Transactional(readOnly = true)
    public List<BankAccount> findAll() {
        return jpa.findAllByClosedFalseOrderByIdAsc().stream()
                .map(SpringDataJpaAccountRepository::toDomain)
                .toList();
    }

    @Override
    @Transactional
    public void update(BankAccount account) {
        if (account == null) {
            throw new IllegalArgumentException("Счёт не может быть null");
        }
        AccountEntity entity = jpa.findByAccountNumber(account.getNumber().value())
                .orElseThrow(() -> new EntityNotFoundException("Счёт не найден: " + account.getNumber().value()));
        if (entity.isClosed()) {
            throw new IllegalStateException("Счёт закрыт: " + account.getNumber().value());
        }

        AccountEntity fresh = toEntity(account);
        entity.setOwner(fresh.getOwner());
        entity.setAccountType(fresh.getAccountType());
        entity.setBalance(fresh.getBalance());
        entity.setMinimumBalance(fresh.getMinimumBalance());
        entity.setCreditLimit(fresh.getCreditLimit());
    }

    @Override
    @Transactional
    public boolean close(AccountNumber number) {
        if (number == null) {
            throw new IllegalArgumentException("Номер счёта не может быть null");
        }
        AccountEntity entity = jpa.findByAccountNumber(number.value()).orElse(null);
        if (entity == null || entity.isClosed()) {
            return false;
        }
        entity.setClosed(true);
        return true;
    }

    @Override
    @Transactional(readOnly = true)
    public boolean isClosed(AccountNumber number) {
        if (number == null) {
            throw new IllegalArgumentException("Номер счёта не может быть null");
        }
        return jpa.findByAccountNumber(number.value())
                .map(AccountEntity::isClosed)
                .orElse(false);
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

    public static BankAccount toDomain(AccountEntity entity) {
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

    public static BigDecimal toMoney(double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP);
    }
}