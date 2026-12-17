package bank.api;

import bank.BankService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

// 12.12 этап 1 + этап 2: контроллер получает BankService через constructor injection
@RestController
public class PingController {

    private final BankService bankService;

    public PingController(BankService bankService) {
        this.bankService = bankService;
    }

    public record PingResponse(String status, String service, int accounts) {
    }

    @GetMapping("/api/ping")
    public PingResponse ping() {
        return new PingResponse("ok", "bank", bankService.getAccountSummaries().size());
    }
}