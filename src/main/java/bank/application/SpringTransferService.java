package bank.application;

import bank.EntityNotFoundException;
import bank.TransferLimitExceededException;
import bank.adapters.SpringDataJpaAccountRepository;
import bank.domain.AccountNumber;
import bank.domain.BankAccount;
import bank.domain.CommissionPolicy;
import bank.jpa.AccountEntity;
import bank.jpa.SpringDataAccountJpaRepository;
import bank.jpa.TransactionJpaRepository;
import bank.jpa.TransactionEntity;
import bank.ports.NotificationService;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

// 12.12 этап 5: транзакционный сервис переводов с @Transactional и блокировкой строк FOR UPDATE
public class SpringTransferService {

    private static final double TRANSFER_LIMIT = 50_000;

    private final SpringDataAccountJpaRepository accountJpa;
    private final TransactionJpaRepository transactionJpa;
    private final CommissionPolicy commissionPolicy;
    private final NotificationService notificationService;

    public SpringTransferService(
            SpringDataAccountJpaRepository accountJpa,
            TransactionJpaRepository transactionJpa,
            CommissionPolicy commissionPolicy,
            NotificationService notificationService) {
        this.accountJpa = accountJpa;
        this.transactionJpa = transactionJpa;
        this.commissionPolicy = commissionPolicy;
        this.notificationService = notificationService;
    }

    public record CompletedTransfer(
            Long transactionId,
            String fromId,
            String toId,
            double amount,
            double commission,
            double fromBalance,
            double toBalance
    ) {
    }

    @Transactional
    public CompletedTransfer transfer(AccountNumber fromNumber, AccountNumber toNumber, double amount) {
        if (amount <= 0) {
            throw new IllegalArgumentException("Amount must be positive");
        }
        if (fromNumber == null || toNumber == null) {
            throw new IllegalArgumentException("Accounts must not be null");
        }
        if (fromNumber.equals(toNumber)) {
            throw new IllegalArgumentException("Cannot transfer to the same account");
        }
        if (amount > TRANSFER_LIMIT) {
            throw new TransferLimitExceededException("Transfer limit exceeded");
        }

        // блокируем счета в едином порядке по номеру, чтобы исключить deadlock
        String firstNum;
        String secondNum;
        if (fromNumber.value().compareTo(toNumber.value()) < 0) {
            firstNum = fromNumber.value();
            secondNum = toNumber.value();
        } else {
            firstNum = toNumber.value();
            secondNum = fromNumber.value();
        }

        AccountEntity firstEntity = loadActiveForUpdate(firstNum);
        AccountEntity secondEntity = loadActiveForUpdate(secondNum);

        AccountEntity fromEntity = firstNum.equals(fromNumber.value()) ? firstEntity : secondEntity;
        AccountEntity toEntity = firstNum.equals(toNumber.value()) ? firstEntity : secondEntity;

        BankAccount from = SpringDataJpaAccountRepository.toDomain(fromEntity);
        BankAccount to = SpringDataJpaAccountRepository.toDomain(toEntity);

        double commission = commissionPolicy.calculate(amount);
        from.withdraw(amount + commission);
        to.deposit(amount);

        BigDecimal newFromBalance = SpringDataJpaAccountRepository.toMoney(from.getBalance());
        BigDecimal newToBalance = SpringDataJpaAccountRepository.toMoney(to.getBalance());
        fromEntity.setBalance(newFromBalance);
        toEntity.setBalance(newToBalance);

        TransactionEntity tx = transactionJpa.saveAndFlush(new TransactionEntity(
                "TRANSFER",
                fromEntity.getId(),
                toEntity.getId(),
                SpringDataJpaAccountRepository.toMoney(amount),
                SpringDataJpaAccountRepository.toMoney(commission),
                "SUCCESS",
                null
        ));

        notificationService.notify("Transfer " + amount + " completed");

        return new CompletedTransfer(
                tx.getId(),
                fromNumber.value(),
                toNumber.value(),
                amount,
                commission,
                newFromBalance.doubleValue(),
                newToBalance.doubleValue()
        );
    }

    private AccountEntity loadActiveForUpdate(String number) {
        return accountJpa.findActiveForUpdate(number).orElseThrow(() -> {
            boolean closed = accountJpa.findByAccountNumber(number)
                    .map(AccountEntity::isClosed)
                    .orElse(false);
            if (closed) {
                return new IllegalStateException("Счёт закрыт: " + number);
            }
            return new EntityNotFoundException("Счёт не найден: " + number);
        });
    }
}