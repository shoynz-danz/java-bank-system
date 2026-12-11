package bank.ports;

import bank.domain.AccountNumber;
import bank.domain.BankAccount;

import java.util.List;
import java.util.Optional;

// 05.12 этап 3: контракт репозитория счетов
public interface AccountRepository {
    void create(BankAccount account);

    Optional<BankAccount> findById(AccountNumber number);

    List<BankAccount> findAll();

    void update(BankAccount account);

    boolean close(AccountNumber number);

    boolean isClosed(AccountNumber number);
}