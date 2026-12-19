package bank.config;

import bank.BankService;
import bank.NoCommission;
import bank.TransferService;
import bank.adapters.ConsoleNotificationAdapter;
import bank.adapters.InMemoryAccountRepository;
import bank.adapters.JdbcAccountRepository;
import bank.adapters.SpringDataJpaAccountRepository;
import bank.db.DbConfig;
import bank.db.DbConnectionFactory;
import bank.domain.CommissionPolicy;
import bank.jpa.SpringDataAccountJpaRepository;
import bank.ports.AccountRepository;
import bank.ports.NotificationService;
import bank.application.SpringTransferService;
import bank.jpa.TransactionJpaRepository;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;



// 12.12 этап 2 + этап 4: выбор реализации AccountRepository (jpa | jdbc | memory)
@Configuration
public class BankConfig {

    @Bean
    @ConditionalOnProperty(name = "bank.storage", havingValue = "memory")
    public AccountRepository inMemoryAccountRepository() {
        return new InMemoryAccountRepository();
    }

    @Bean
    @ConditionalOnProperty(name = "bank.storage", havingValue = "jdbc")
    public AccountRepository jdbcAccountRepository() {
        DbConfig config = DbConfig.load();
        DbConnectionFactory factory = new DbConnectionFactory(config);
        return new JdbcAccountRepository(factory);
    }

    @Bean
    @ConditionalOnProperty(name = "bank.storage", havingValue = "jpa", matchIfMissing = true)
    public AccountRepository springDataJpaAccountRepository(SpringDataAccountJpaRepository jpa) {
        return new SpringDataJpaAccountRepository(jpa);
    }

    @Bean
    public CommissionPolicy commissionPolicy() {
        return new NoCommission();
    }

    @Bean
    public NotificationService notificationService() {
        return new ConsoleNotificationAdapter();
    }

    @Bean
    public TransferService transferService(
            CommissionPolicy commissionPolicy,
            NotificationService notificationService) {
        return new TransferService(commissionPolicy, notificationService);
    }

    @Bean
    public BankService bankService(
            AccountRepository accountRepository,
            TransferService transferService) {
        return new BankService(accountRepository, transferService);
    }

    // 12.12 этап 5: транзакционный сервис переводов JPA
    @Bean
    public SpringTransferService springTransferService(
            SpringDataAccountJpaRepository accountJpa,
            TransactionJpaRepository transactionJpa,
            CommissionPolicy commissionPolicy,
            NotificationService notificationService) {
        return new SpringTransferService(accountJpa, transactionJpa, commissionPolicy, notificationService);
    }
}