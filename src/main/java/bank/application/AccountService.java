package bank.application;

import bank.EntityNotFoundException;
import bank.Repository;
import bank.domain.AccountNumber;
import bank.domain.BankAccount;
import bank.ports.AccountRepository;

import java.util.List;
import java.util.Optional;

/*
07.11 этап 2: сервис отвечает только за управление счетами (SRP).
05.12 этап 4: работа через AccountRepository, операции deposit/withdraw с сохранением в БД и проверкой закрытия.
 */
public class AccountService {

    private final AccountRepository accounts;

    public AccountService(AccountRepository accounts) {
        if (accounts == null) {
            throw new IllegalArgumentException("счета null");
        }
        this.accounts = accounts;
    }

    // старый конструктор оставляем, чтобы не ломать существующие тесты
    public AccountService(Repository<AccountNumber, BankAccount> legacyRepository) {
        if (legacyRepository == null) {
            throw new IllegalArgumentException("счета null");
        }
        this.accounts = new LegacyRepositoryAdapter(legacyRepository);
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
        BankAccount account = requireActiveAccount(number);
        account.deposit(amount);
        accounts.update(account);
    }

    public void withdraw(AccountNumber number, double amount) {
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