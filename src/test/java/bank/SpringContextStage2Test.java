package bank;

import bank.adapters.InMemoryAccountRepository;
import bank.api.PingController;
import bank.ports.AccountRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import static org.junit.jupiter.api.Assertions.*;

// 12.12 этап 2: проверка контекста, бинов и constructor injection в контроллере
@SpringBootTest(properties = "bank.storage=memory")
class SpringContextStage2Test {

    @Autowired
    private AccountRepository accountRepository;

    @Autowired
    private TransferService transferService;

    @Autowired
    private BankService bankService;

    @Autowired
    private PingController pingController;

    @Test
    void contextLoadsWithSelectedRepositoryAndConstructorInjectedController() {
        assertInstanceOf(InMemoryAccountRepository.class, accountRepository);
        assertNotNull(transferService);
        assertNotNull(bankService);

        PingController.PingResponse response = pingController.ping();
        assertEquals("ok", response.status());
        assertEquals("bank", response.service());
    }
}