package bank.api.dto;

import bank.domain.BankAccount;

// 12.12 этап 3: выходной DTO счёта (не отдаём доменную сущность или Entity напрямую)
public record AccountResponse(
        String number,
        String owner,
        String type,
        double balance
) {
    public static AccountResponse from(BankAccount account) {
        return new AccountResponse(
                account.getNumber().value(),
                account.getOwner(),
                account.getClass().getSimpleName(),
                account.getBalance()
        );
    }
}