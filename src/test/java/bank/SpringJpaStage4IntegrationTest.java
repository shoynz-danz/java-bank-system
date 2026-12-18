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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

// 12.12 этап 4: проверка REST API поверх PostgreSQL + Spring Data JPA (bank_test)
@SpringBootTest
@AutoConfigureMockMvc
class SpringJpaStage4IntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @DynamicPropertySource
    static void testDb(DynamicPropertyRegistry registry) {
        DbConfig cfg = TestDbSupport.loadTestConfig();
        registry.add("spring.datasource.url", cfg::url);
        registry.add("spring.datasource.username", cfg::user);
        registry.add("spring.datasource.password", cfg::password);
        registry.add("bank.storage", () -> "jpa");
    }

    @BeforeEach
    void cleanDb() throws Exception {
        TestDbSupport.cleanDatabase(new DbConnectionFactory(TestDbSupport.loadTestConfig()));
    }

    @Test
    void accountsPersistInPostgresViaSpringDataJpa() throws Exception {
        mockMvc.perform(post("/api/accounts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"number":"0000000051","owner":"Oleg","type":"DEBIT","initialBalance":1500}
                                """))
                .andExpect(status().isCreated());

        assertEquals(1500.0, TestDbSupport.readBalanceDirect(
                new DbConnectionFactory(TestDbSupport.loadTestConfig()), "0000000051"));

        mockMvc.perform(get("/api/accounts/0000000051"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.owner").value("Oleg"))
                .andExpect(jsonPath("$.balance").value(1500.0));
    }
}