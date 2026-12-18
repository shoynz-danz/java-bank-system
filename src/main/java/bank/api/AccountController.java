package bank.api;

import bank.AccountFactory;
import bank.BankService;
import bank.DefaultAccountFactory;
import bank.EntityNotFoundException;
import bank.api.dto.AccountResponse;
import bank.api.dto.CreateAccountRequest;
import bank.domain.AccountNumber;
import bank.domain.BankAccount;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.List;

// 12.12 этап 3: REST API для создания, просмотра и списка счетов
@RestController
@RequestMapping("/api/accounts")
public class AccountController {

    private final BankService bankService;
    private final AccountFactory accountFactory = new DefaultAccountFactory();

    public AccountController(BankService bankService) {
        this.bankService = bankService;
    }

    @GetMapping
    public List<AccountResponse> getAll() {
        return bankService.sortedByNumber().stream()
                .map(AccountResponse::from)
                .toList();
    }

    @GetMapping("/{id}")
    public AccountResponse getById(@PathVariable String id) {
        AccountNumber number = new AccountNumber(id);
        BankAccount account = bankService.findAccount(number);
        if (account == null) {
            throw new EntityNotFoundException("Счёт не найден: " + id);
        }
        return AccountResponse.from(account);
    }

    @PostMapping
    public ResponseEntity<AccountResponse> create(@Valid @RequestBody CreateAccountRequest request) {
        AccountNumber number = new AccountNumber(request.number());
        if (bankService.findAccount(number) != null) {
            throw new IllegalStateException("Счёт с номером " + number.value() + " уже существует");
        }

        BankAccount account = accountFactory.create(
                request.type(),
                number,
                request.owner().trim(),
                request.initialBalance()
        );
        bankService.openAccount(account);

        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}")
                .buildAndExpand(account.getId().value())
                .toUri();
        return ResponseEntity.created(location).body(AccountResponse.from(account));
    }
}