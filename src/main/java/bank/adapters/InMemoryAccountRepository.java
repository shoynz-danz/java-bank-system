package bank.adapters;

import bank.EntityNotFoundException;
import bank.domain.AccountNumber;
import bank.domain.BankAccount;
import bank.ports.AccountRepository;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

// 07.11 этап 5 + 05.12 этап 3: адаптер репозитория в памяти под обновлённый контракт
public class InMemoryAccountRepository implements AccountRepository {

    private final Map<AccountNumber, BankAccount> data = new HashMap<>();
    private final Set<AccountNumber> closed = new HashSet<>();

    @Override
    public void create(BankAccount account) {
        if (account == null) {
            throw new IllegalArgumentException("Счёт не может быть null");
        }
        if (data.containsKey(account.getId())) {
            throw new IllegalStateException("Счёт с номером " + account.getId().value() + " уже существует");
        }
        data.put(account.getId(), account);
    }

    @Override
    public Optional<BankAccount> findById(AccountNumber number) {
        if (closed.contains(number)) {
            return Optional.empty();
        }
        return Optional.ofNullable(data.get(number));
    }

    @Override
    public List<BankAccount> findAll() {
        List<BankAccount> result = new ArrayList<>();
        for (BankAccount account : data.values()) {
            if (!closed.contains(account.getId())) {
                result.add(account);
            }
        }
        return result;
    }

    @Override
    public void update(BankAccount account) {
        if (account == null) {
            throw new IllegalArgumentException("Счёт не может быть null");
        }
        if (closed.contains(account.getId())) {
            throw new IllegalStateException("Счёт закрыт: " + account.getId().value());
        }
        if (!data.containsKey(account.getId())) {
            throw new EntityNotFoundException("Счёт не найден: " + account.getId().value());
        }
        data.put(account.getId(), account);
    }

    @Override
    public boolean close(AccountNumber number) {
        if (!data.containsKey(number) || closed.contains(number)) {
            return false;
        }
        return closed.add(number);
    }

    @Override
    public boolean isClosed(AccountNumber number) {
        return closed.contains(number);
    }
}