package bank;

import bank.adapters.JdbcAccountRepository;
import bank.adapters.JpaAccountRepository;
import bank.application.AccountService;
import bank.db.DbConfig;
import bank.db.DbConnectionFactory;
import bank.domain.AccountNumber;
import bank.domain.BankAccount;
import bank.jpa.JpaFactory;
import jakarta.persistence.EntityManagerFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

// 05.12 этап 8: интеграционные тесты JpaAccountRepository на реальной PostgreSQL (без моков)
class JpaAccountRepositoryIntegrationTest {

    private static DbConnectionFactory factory;
    private static EntityManagerFactory emf;
    private static JpaAccountRepository jpaRepository;
    private static JdbcAccountRepository jdbcRepository;

    @BeforeAll
    static void initDb() throws Exception {
        DbConfig testConfig = TestDbSupport.loadTestConfig();
        factory = new DbConnectionFactory(testConfig);
        factory.checkConnection();
        TestDbSupport.ensureSchema(factory);

        emf = JpaFactory.create(testConfig);
        jpaRepository = new JpaAccountRepository(emf);
        jdbcRepository = new JdbcAccountRepository(factory);
    }

    @BeforeEach
    void resetTables() throws Exception {
        TestDbSupport.cleanDatabase(factory);
    }

    @AfterAll
    static void closeEmf() {
        if (emf != null) {
            emf.close();
        }
    }

    @Test
    void jpaCrudRestoresAllTypesAndClosesAccount() {
        AccountService service = new AccountService(jpaRepository);
        service.open(new DebitAccount("0000000001", "Ivan", 1000.0));
        service.open(new SavingsAccount("0000000002", "Petr", 5000.0, 1000.0));
        service.open(new CreditAccount("0000000003", "Anna", 1000.0, 5000.0));

        List<BankAccount> all = service.findAll();
        assertEquals(3, all.size());
        assertInstanceOf(SavingsAccount.class, service.find(new AccountNumber("0000000002")).orElseThrow());
        assertInstanceOf(CreditAccount.class, service.find(new AccountNumber("0000000003")).orElseThrow());

        service.deposit(new AccountNumber("0000000001"), 500.0);
        assertEquals(1500.0, service.find(new AccountNumber("0000000001")).orElseThrow().getBalance());

        assertTrue(service.close(new AccountNumber("0000000001")));
        assertTrue(service.isClosed(new AccountNumber("0000000001")));
        assertTrue(service.find(new AccountNumber("0000000001")).isEmpty());
    }

    @Test
    void jpaRejectsDuplicateAccountNumber() {
        jpaRepository.create(new DebitAccount("0000000001", "Ivan", 1000.0));
        assertThrows(IllegalStateException.class,
                () -> jpaRepository.create(new DebitAccount("0000000001", "Dup", 200.0)));
    }

    @Test
    void jpaDirtyCheckingUpdatesBalanceWithoutExplicitUpdate() throws Exception {
        AccountNumber acc = new AccountNumber("0000000041");
        jpaRepository.create(new DebitAccount(acc, "Elena", 1000.0));

        jpaRepository.updateBalanceDirtyChecking(acc, 2750.0);

        assertEquals(2750.0, jpaRepository.findById(acc).orElseThrow().getBalance());
        assertEquals(2750.0, TestDbSupport.readBalanceDirect(factory, "0000000041"));
    }

    @Test
    void jpaAndJdbcShareSameSchema() {
        AccountNumber acc = new AccountNumber("0000000042");
        jdbcRepository.create(new DebitAccount(acc, "Shared", 1000.0));

        AccountService jpaService = new AccountService(jpaRepository);
        jpaService.deposit(acc, 400.0);

        assertEquals(1400.0, jdbcRepository.findById(acc).orElseThrow().getBalance());
    }
}