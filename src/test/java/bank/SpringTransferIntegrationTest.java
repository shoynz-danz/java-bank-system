package bank;

import bank.db.DbConfig;
import bank.db.DbConnectionFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

// 12.12 этап 5: проверка POST /api/transfers (200, 409, 404, 400) и записи в transactions
@SpringBootTest
@AutoConfigureMockMvc
class SpringTransferIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    private DbConnectionFactory testFactory;

    @DynamicPropertySource
    static void testDb(DynamicPropertyRegistry registry) {
        DbConfig cfg = TestDbSupport.loadTestConfig();
        registry.add("spring.datasource.url", cfg::url);
        registry.add("spring.datasource.username", cfg::user);
        registry.add("spring.datasource.password", cfg::password);
        registry.add("bank.storage", () -> "jpa");
    }

    @BeforeEach
    void setup() throws Exception {
        testFactory = new DbConnectionFactory(TestDbSupport.loadTestConfig());
        TestDbSupport.cleanDatabase(testFactory);

        mockMvc.perform(post("/api/accounts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"number":"0000000061","owner":"Alice","type":"DEBIT","initialBalance":1000}
                                """))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/accounts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"number":"0000000062","owner":"Bob","type":"DEBIT","initialBalance":500}
                                """))
                .andExpect(status().isCreated());
    }

    @Test
    void successfulTransferUpdatesBalancesAndWritesTransaction() throws Exception {
        mockMvc.perform(post("/api/transfers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"fromId":"0000000061","toId":"0000000062","amount":100}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCESS"))
                .andExpect(jsonPath("$.fromBalance").value(900.0))
                .andExpect(jsonPath("$.toBalance").value(600.0));

        assertEquals(900.0, TestDbSupport.readBalanceDirect(testFactory, "0000000061"));
        assertEquals(600.0, TestDbSupport.readBalanceDirect(testFactory, "0000000062"));
        assertEquals(1, TestDbSupport.countTransactionsDirect(testFactory));
    }

    @Test
    void insufficientFundsReturns409AndKeepsBalances() throws Exception {
        mockMvc.perform(post("/api/transfers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"fromId":"0000000061","toId":"0000000062","amount":1100}
                                """))
                .andExpect(status().isConflict());

        assertEquals(1000.0, TestDbSupport.readBalanceDirect(testFactory, "0000000061"));
        assertEquals(500.0, TestDbSupport.readBalanceDirect(testFactory, "0000000062"));
        assertEquals(0, TestDbSupport.countTransactionsDirect(testFactory));
    }

    @Test
    void missingAccountReturns404() throws Exception {
        mockMvc.perform(post("/api/transfers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"fromId":"0000000061","toId":"9999999999","amount":100}
                                """))
                .andExpect(status().isNotFound());

        assertEquals(1000.0, TestDbSupport.readBalanceDirect(testFactory, "0000000061"));
        assertEquals(0, TestDbSupport.countTransactionsDirect(testFactory));
    }

    @Test
    void invalidAmountSelfTransferAndOverLimitReturn400() throws Exception {
        mockMvc.perform(post("/api/transfers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"fromId":"0000000061","toId":"0000000062","amount":-50}
                                """))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/transfers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"fromId":"0000000061","toId":"0000000061","amount":100}
                                """))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/transfers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"fromId":"0000000061","toId":"0000000062","amount":60000}
                                """))
                .andExpect(status().isBadRequest());

        assertEquals(0, TestDbSupport.countTransactionsDirect(testFactory));
    }
}