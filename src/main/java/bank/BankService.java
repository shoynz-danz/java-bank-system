package bank;

import bank.domain.AccountNumber;
import bank.domain.BankAccount;
import bank.ports.AccountRepository;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Predicate;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.concurrent.atomic.AtomicInteger;

/*
17.10 этап 1: сервис владеет счетами.
клиент ходит сюда, а не в Repository напрямую.

07.11 этап 1: архитектурная диагностика (нарушение SRP).
Причины для изменения BankService сейчас смешаны в одном классе:
1. управление счетами (openAccount, findAccount, closeAccount);
2. переводы между счетами (transfer);
3. отчёты и аналитика (totalBalance, averageBalance, richestAccount, getAccountSummaries);
4. фильтрация и сортировка (findAccounts, sortedAccounts).
 */
public class BankService {

    private final Repository<AccountNumber, BankAccount> accounts;
    private final TransferService transferService;
    private final BlockedAccountRegistry blockedAccounts;
    private final AtomicInteger successfulTransfers = new AtomicInteger();
    private final AtomicInteger failedTransfers = new AtomicInteger();

    public BankService(
            Repository<AccountNumber, BankAccount> accounts,
            TransferService transferService) {
        this(accounts, transferService, new BlockedAccountRegistry());
    }

    public BankService(
            Repository<AccountNumber, BankAccount> accounts,
            TransferService transferService,
            BlockedAccountRegistry blockedAccounts) {
        if (accounts == null) {
            throw new IllegalArgumentException("счета null");
        }
        if (transferService == null) {
            throw new IllegalArgumentException("переводы null");
        }
        if (blockedAccounts == null) {
            throw new IllegalArgumentException("блокировки null");
        }
        this.accounts = accounts;
        this.transferService = transferService;
        this.blockedAccounts = blockedAccounts;
    }

    public void openAccount(BankAccount account) {
        if (account == null) {
            throw new IllegalArgumentException("счёт null");
        }
        accounts.save(account);
    }

    public BankAccount findAccount(AccountNumber number) {
        return accounts.findById(number);
    }

    @RequiresRole("ADMIN")
    public boolean closeAccount(AccountNumber number) {
        return accounts.deleteById(number);
    }

    // 17.10 этап 2 + 21.11 этап 9: перевод по номерам + потокобезопасные счётчики
    public void transfer(AccountNumber fromNumber, AccountNumber toNumber, double amount) {
        try {
            BankAccount from = accounts.findById(fromNumber);
            if (from == null) {
                throw new EntityNotFoundException("счёт не найден");
            }
            BankAccount to = accounts.findById(toNumber);
            if (to == null) {
                throw new EntityNotFoundException("счёт не найден");
            }
            transferService.transfer(from, to, amount);
            successfulTransfers.incrementAndGet();
        } catch (RuntimeException e) {
            failedTransfers.incrementAndGet();
            throw e;
        }
    }

    // 24.10 этап 3: ищем счета по условию, не показываем внутреннее хранилище
    public List<BankAccount> findAccounts(Predicate<? super BankAccount> condition) {
        List<BankAccount> all = accounts.findAll();
        return CollectionFunctions.filter(all, condition);
    }

    // 24.10 этап 5: сортировка счетов через переданный компаратор
    public List<BankAccount> sortedAccounts(Comparator<? super BankAccount> comparator) {
        List<BankAccount> result = new ArrayList<>(accounts.findAll());
        result.sort(comparator);
        return result;
    }

    // 31.10 этап 2: отбор счетов через Stream API
    public List<BankAccount> findRichAccounts(double minBalance) {
        return accounts.findAll().stream()
                .filter(acc -> acc.getBalance() >= minBalance)
                .toList();
    }

    public List<BankAccount> findDebitAccounts() {
        return accounts.findAll().stream()
                .filter(DebitAccount.class::isInstance)
                .toList();
    }

    public List<BankAccount> findAccountsByOwner(String owner) {
        return accounts.findAll().stream()
                .filter(acc -> acc.getOwner().equals(owner))
                .toList();
    }

    // 31.10 этап 3: преобразование в AccountSummary через map и method reference
    public List<AccountSummary> getAccountSummaries() {
        return accounts.findAll().stream()
                .map(this::toSummary)
                .toList();
    }

    private AccountSummary toSummary(BankAccount account) {
        return new AccountSummary(
                account.getId(),
                account.getClass().getSimpleName(),
                account.getBalance()
        );
    }

    // 31.10 этап 4: сортировка через stream().sorted()
    public List<BankAccount> richestFirst() {
        return accounts.findAll().stream()
                .sorted(Comparator
                        .comparingDouble(BankAccount::getBalance)
                        .reversed())
                .toList();
    }

    public List<BankAccount> sortedByNumber() {
        return accounts.findAll().stream()
                .sorted(Comparator.comparing(acc -> acc.getId().value()))
                .toList();
    }

    public List<BankAccount> sortedByTypeThenBalance() {
        return accounts.findAll().stream()
                .sorted(Comparator
                        .comparing((BankAccount acc) -> acc.getClass().getSimpleName())
                        .thenComparingDouble(BankAccount::getBalance))
                .toList();
    }

    public List<BankAccount> sortedByOwnerThenNumber() {
        return accounts.findAll().stream()
                .sorted(Comparator
                        .comparing(BankAccount::getOwner)
                        .thenComparing(acc -> acc.getId().value()))
                .toList();
    }

    // 31.10 этап 5: short-circuit операции
    public boolean hasBlockedAccounts() {
        return accounts.findAll().stream()
                .anyMatch(acc -> blockedAccounts.isBlocked(acc.getId()));
    }

    public boolean allAccountsPositive() {
        return accounts.findAll().stream()
                .allMatch(acc -> acc.getBalance() > 0);
    }

    public boolean noCreditAccounts() {
        return accounts.findAll().stream()
                .noneMatch(CreditAccount.class::isInstance);
    }

    // 31.10 этап 6: findFirst и Optional
    public Optional<BankAccount> findFirstRichAccount(double minBalance) {
        return accounts.findAll().stream()
                .filter(acc -> acc.getBalance() >= minBalance)
                .findFirst();
    }

    // 21.11 этап 7: консистентный снимок общего баланса (в том же порядке блокировок)
    public double totalBalance() {
        List<BankAccount> sorted = sortedByNumber();
        return sumLocked(sorted, 0);
    }

    private double sumLocked(List<BankAccount> sorted, int index) {
        if (index == sorted.size()) {
            return 0.0;
        }
        BankAccount acc = sorted.get(index);
        synchronized (acc) {
            return acc.getBalance() + sumLocked(sorted, index + 1);
        }
    }

    public OptionalDouble averageBalance() {
        return accounts.findAll().stream()
                .mapToDouble(BankAccount::getBalance)
                .average();
    }

    public Optional<BankAccount> richestAccount() {
        return accounts.findAll().stream()
                .max(Comparator.comparingDouble(BankAccount::getBalance));
    }

    // 21.11 этап 9: потокобезопасная статистика
    public int successfulTransfers() {
        return successfulTransfers.get();
    }

    public int failedTransfers() {
        return failedTransfers.get();
    }

    // 12.12 этап 2: конструктор под AccountRepository для Spring DI
    public BankService(
            AccountRepository accountRepository,
            TransferService transferService) {
        this(toRepository(accountRepository), transferService, new BlockedAccountRegistry());
    }

    private static Repository<AccountNumber, BankAccount> toRepository(AccountRepository accountRepository) {
        if (accountRepository == null) {
            throw new IllegalArgumentException("счета null");
        }
        return new AccountRepositoryBridge(accountRepository);
    }

    private static class AccountRepositoryBridge implements Repository<AccountNumber, BankAccount> {
        private final AccountRepository delegate;

        private AccountRepositoryBridge(AccountRepository delegate) {
            this.delegate = delegate;
        }

        @Override
        public void save(BankAccount value) {
            if (value == null) {
                throw new IllegalArgumentException("счёт null");
            }
            if (delegate.findById(value.getId()).isPresent()) {
                delegate.update(value);
            } else {
                delegate.create(value);
            }
        }

        @Override
        public BankAccount findById(AccountNumber id) {
            return delegate.findById(id).orElse(null);
        }

        @Override
        public boolean existsById(AccountNumber id) {
            return delegate.findById(id).isPresent();
        }

        @Override
        public boolean deleteById(AccountNumber id) {
            return delegate.close(id);
        }

        @Override
        public List<BankAccount> findAll() {
            return delegate.findAll();
        }

        @Override
        public int size() {
            return delegate.findAll().size();
        }
    }
}