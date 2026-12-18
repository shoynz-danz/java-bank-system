package bank;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

// 12.12 этап 1 + этап 4: точка входа Spring Boot
@SpringBootApplication
public class BankApplication {

    static {
        System.setProperty("net.bytebuddy.experimental", "true");
    }

    public static void main(String[] args) {
        SpringApplication.run(BankApplication.class, args);
    }
}