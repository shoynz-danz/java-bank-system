package bank.jpa;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;

// 05.12 этап 7: JPA-сущность таблицы accounts
@Entity
@Table(name = "accounts")
public class AccountEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "account_number", nullable = false, unique = true, length = 20)
    private String accountNumber;

    @Column(name = "owner", nullable = false, length = 200)
    private String owner;

    @Column(name = "account_type", nullable = false, length = 20)
    private String accountType;

    @Column(name = "balance", nullable = false, precision = 19, scale = 2)
    private BigDecimal balance;

    @Column(name = "minimum_balance", precision = 19, scale = 2)
    private BigDecimal minimumBalance;

    @Column(name = "credit_limit", precision = 19, scale = 2)
    private BigDecimal creditLimit;

    @Column(name = "closed", nullable = false)
    private boolean closed;

    protected AccountEntity() {
    }

    public AccountEntity(
            String accountNumber,
            String owner,
            String accountType,
            BigDecimal balance,
            BigDecimal minimumBalance,
            BigDecimal creditLimit,
            boolean closed) {
        this.accountNumber = accountNumber;
        this.owner = owner;
        this.accountType = accountType;
        this.balance = balance;
        this.minimumBalance = minimumBalance;
        this.creditLimit = creditLimit;
        this.closed = closed;
    }

    public Long getId() { return id; }
    public String getAccountNumber() { return accountNumber; }
    public String getOwner() { return owner; }
    public String getAccountType() { return accountType; }
    public BigDecimal getBalance() { return balance; }
    public BigDecimal getMinimumBalance() { return minimumBalance; }
    public BigDecimal getCreditLimit() { return creditLimit; }
    public boolean isClosed() { return closed; }

    public void setOwner(String owner) { this.owner = owner; }
    public void setAccountType(String accountType) { this.accountType = accountType; }
    public void setBalance(BigDecimal balance) { this.balance = balance; }
    public void setMinimumBalance(BigDecimal minimumBalance) { this.minimumBalance = minimumBalance; }
    public void setCreditLimit(BigDecimal creditLimit) { this.creditLimit = creditLimit; }
    public void setClosed(boolean closed) { this.closed = closed; }
}