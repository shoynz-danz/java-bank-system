package bank;

import bank.adapters.JdbcAccountRepository;
import bank.adapters.JdbcTransactionJournal;
import bank.application.AccountService;
import bank.application.BankReports;
import bank.db.DbConnectionFactory;
import bank.domain.AccountNumber;
import bank.domain.BankAccount;
import bank.domain.BankOperation;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

// 05.12 этап 8: интеграционные тесты JDBC, схемы БД, транзакций, rollback и журнала
class PostgresPersistenceIntegrationTest {

    private static DbConnectionFactory factory;
    private static JdbcAccountRepository repository;
    private static JdbcTransactionJournal journal;

    @BeforeAll
    static void initDb() throws Exception {
        factory = new DbConnectionFactory(TestDbSupport.loadTestConfig());
        factory.checkConnection();
        TestDbSupport.ensureSchema(factory);
        repository = new JdbcAccountRepository(factory);
        journal = new JdbcTransactionJournal(factory);
    }

    @BeforeEach
    void resetTables() throws Exception {
        TestDbSupport.cleanDatabase(factory);
    }

    @Test
    void jdbcCrudAndTypeRestoration() throws Exception {
        repository.create(new DebitAccount("0000000001", "Ivan", 1000.0));
        repository.create(new SavingsAccount("0000000002", "Petr", 5000.0, 1000.0));
        CreditAccount credit = new CreditAccount("0000000003", "Anna", 1000.0, 5000.0);
        credit.withdraw(4000.0); // баланс -3000.0
        repository.create(credit);

        List<BankAccount> all = repository.findAll();
        assertEquals(3, all.size());
        assertInstanceOf(DebitAccount.class, repository.findById(new AccountNumber("0000000001")).orElseThrow());

        SavingsAccount loadedSavings = assertInstanceOf(
                SavingsAccount.class, repository.findById(new AccountNumber("0000000002")).orElseThrow());
        assertEquals(1000.0, loadedSavings.getMinimumBalance());

        CreditAccount loadedCredit = assertInstanceOf(
                CreditAccount.class, repository.findById(new AccountNumber("0000000003")).orElseThrow());
        assertEquals(-3000.0, loadedCredit.getBalance());
        assertEquals(5000.0, loadedCredit.getCreditLimit());

        assertTrue(repository.close(new AccountNumber("0000000001")));
        assertTrue(repository.isClosed(new AccountNumber("0000000001")));
        assertTrue(repository.findById(new AccountNumber("0000000001")).isEmpty());
        assertEquals(2, repository.findAll().size());
    }

    @Test
    void schemaConstraintsRejectDuplicateAndInvalidDebitBalance() {
        repository.create(new DebitAccount("0000000001", "Ivan", 1000.0));
        assertThrows(IllegalStateException.class,
                () -> repository.create(new DebitAccount("0000000001", "Dup", 500.0)));

        assertThrows(SQLException.class, () -> {
            try (Connection c = factory.getConnection();
                 PreparedStatement ps = c.prepareStatement(
                         "INSERT INTO accounts (account_number, owner, account_type, balance) "
                                 + "VALUES ('0000000099', 'Bad', 'DEBIT', -100.00)")) {
                ps.executeUpdate();
            }
        });

        assertThrows(SQLException.class, () -> {
            try (Connection c = factory.getConnection();
                 PreparedStatement ps = c.prepareStatement(
                         "INSERT INTO accounts (account_number, owner, account_type, balance) "
                                 + "VALUES ('123', 'BadFormat', 'DEBIT', 100.00)")) {
                ps.executeUpdate();
            }
        });
    }

    @Test
    void accountOperationsPersistAndClosedAccountRejectsOperations() throws Exception {
        AccountService accountService = new AccountService(factory, repository, journal);
        AccountNumber acc = new AccountNumber("0000000010");

        accountService.open(new DebitAccount(acc, "Alex", 1000.0));
        accountService.deposit(acc, 200.0);
        accountService.withdraw(acc, 300.0);
        assertEquals(900.0, TestDbSupport.readBalanceDirect(factory, "0000000010"));

        assertThrows(InsufficientFundsException.class, () -> accountService.withdraw(acc, 1000.0));
        assertEquals(900.0, TestDbSupport.readBalanceDirect(factory, "0000000010"));

        assertTrue(accountService.close(acc));
        assertThrows(IllegalStateException.class, () -> accountService.deposit(acc, 100.0));
        assertThrows(IllegalStateException.class, () -> accountService.withdraw(acc, 50.0));
    }

    @Test
    void successfulTransferUpdatesBalancesAndJournalInOneTransaction() throws Exception {
        AccountNumber accA = new AccountNumber("0000000021");
        AccountNumber accB = new AccountNumber("0000000022");
        repository.create(new DebitAccount(accA, "Alice", 1000.0));
        repository.create(new DebitAccount(accB, "Bob", 500.0));

        TransferService transferService = new TransferService(
                new NoCommission(), msg -> {}, factory, repository, journal);
        transferService.transfer(accA, accB, 100.0);

        assertEquals(900.0, TestDbSupport.readBalanceDirect(factory, "0000000021"));
        assertEquals(600.0, TestDbSupport.readBalanceDirect(factory, "0000000022"));

        List<BankOperation> ops = journal.findSuccessful();
        assertEquals(1, ops.size());
        assertEquals(TransactionType.TRANSFER, ops.get(0).type());
        assertEquals(100.0, ops.get(0).amount());
        assertEquals(100.0, journal.totalSuccessfulAmount());
    }

    @Test
    void crashAfterWithdrawRollsBackBothBalancesAndWritesNoSuccessJournal() throws Exception {
        AccountNumber accA = new AccountNumber("0000000021");
        AccountNumber accB = new AccountNumber("0000000022");
        repository.create(new DebitAccount(accA, "Alice", 1000.0));
        repository.create(new DebitAccount(accB, "Bob", 500.0));

        TransferService crashing = new TransferService(
                new NoCommission(),
                msg -> {},
                new BlockedAccountRegistry(),
                null,
                factory,
                repository,
                journal,
                () -> { throw new IllegalStateException("Simulated crash after withdraw"); }
        );

        assertThrows(IllegalStateException.class, () -> crashing.transfer(accA, accB, 100.0));
        assertEquals(1000.0, TestDbSupport.readBalanceDirect(factory, "0000000021"));
        assertEquals(500.0, TestDbSupport.readBalanceDirect(factory, "0000000022"));
        assertTrue(journal.findSuccessful().isEmpty());
    }

    @Test
    void journalWriteFailureRollsBackWholeTransfer() throws Exception {
        AccountNumber accA = new AccountNumber("0000000021");
        AccountNumber accB = new AccountNumber("0000000022");
        repository.create(new DebitAccount(accA, "Alice", 1000.0));
        repository.create(new DebitAccount(accB, "Bob", 500.0));

        JdbcTransactionJournal brokenJournal = new JdbcTransactionJournal(
                factory,
                () -> { throw new IllegalStateException("Journal write failed"); }
        );
        TransferService brokenTransfer = new TransferService(
                new NoCommission(), msg -> {}, factory, repository, brokenJournal);

        assertThrows(IllegalStateException.class, () -> brokenTransfer.transfer(accA, accB, 250.0));
        assertEquals(1000.0, TestDbSupport.readBalanceDirect(factory, "0000000021"));
        assertEquals(500.0, TestDbSupport.readBalanceDirect(factory, "0000000022"));
        assertEquals(0, TestDbSupport.countTransactionsDirect(factory));
    }

    @Test
    void accountHistoryDoesNotMixForeignAccounts() {
        AccountService accountService = new AccountService(factory, repository, journal);
        TransferService transferService = new TransferService(
                new NoCommission(), msg -> {}, factory, repository, journal);

        AccountNumber acc1 = new AccountNumber("0000000031");
        AccountNumber acc2 = new AccountNumber("0000000032");
        AccountNumber acc3 = new AccountNumber("0000000033");

        accountService.open(new DebitAccount(acc1, "Ivan", 1000.0));
        accountService.open(new DebitAccount(acc2, "Petr", 500.0));
        accountService.open(new DebitAccount(acc3, "Anna", 2000.0));

        accountService.deposit(acc1, 300.0);
        transferService.transfer(acc1, acc2, 100.0);
        accountService.deposit(acc3, 500.0);

        List<BankOperation> acc1History = journal.findByAccount(acc1);
        assertEquals(2, acc1History.size());
        assertEquals(400.0, BankReports.totalSuccessfulAmount(acc1History));
        assertEquals(900.0, journal.totalSuccessfulAmount());
    }
}