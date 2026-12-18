package bank;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

// 12.12 этап 3: проверка REST API счетов (200, 201 + Location, 400, 404)
@SpringBootTest(properties = "bank.storage=memory")
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class AccountControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void createTwoAccountsThenListAndFindById() throws Exception {
        mockMvc.perform(post("/api/accounts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"number":"0000000001","owner":"Ivan","type":"DEBIT","initialBalance":1000}
                                """))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "http://localhost/api/accounts/0000000001"))
                .andExpect(jsonPath("$.number").value("0000000001"))
                .andExpect(jsonPath("$.balance").value(1000.0));

        mockMvc.perform(post("/api/accounts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"number":"0000000002","owner":"Petr","type":"SAVINGS","initialBalance":5000}
                                """))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "http://localhost/api/accounts/0000000002"));

        mockMvc.perform(get("/api/accounts"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));

        mockMvc.perform(get("/api/accounts/0000000001"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.owner").value("Ivan"));

        mockMvc.perform(get("/api/accounts/9999999999"))
                .andExpect(status().isNotFound());
    }

    @Test
    void rejectNegativeAmountAndBlankOwner() throws Exception {
        mockMvc.perform(post("/api/accounts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"number":"0000000003","owner":"Anna","type":"DEBIT","initialBalance":-50}
                                """))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/accounts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"number":"0000000004","owner":"   ","type":"DEBIT","initialBalance":100}
                                """))
                .andExpect(status().isBadRequest());
    }
}