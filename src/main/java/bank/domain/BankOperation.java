package bank.domain;

import bank.TransactionStatus;
import bank.TransactionType;

import java.time.Instant;

// 05.12 этап 6: модель операции журнала со счетами, комиссией, статусом и временем
public record BankOperation(
        Long id,
        TransactionType type,
        AccountNumber fromAccount,
        AccountNumber toAccount,
        double amount,
        double commission,
        TransactionStatus status,
        String errorMessage,
        Instant createdAt
) {
    public Transaction toTransaction(AccountNumber perspectiveAccount) {
        AccountNumber acc = perspectiveAccount != null
                ? perspectiveAccount
                : (fromAccount != null ? fromAccount : toAccount);
        return new Transaction(id, type, acc, amount, status);
    }
}