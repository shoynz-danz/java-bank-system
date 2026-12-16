package bank.api;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

// 12.12 этап 1: контроллер проверки старта приложения
@RestController
public class PingController {

    public record PingResponse(String status, String service) {
    }

    @GetMapping("/api/ping")
    public PingResponse ping() {
        return new PingResponse("ok", "bank");
    }
}