package bank.api;

import bank.api.dto.TransferRequestDto;
import bank.api.dto.TransferResponse;
import bank.application.SpringTransferService;
import bank.domain.AccountNumber;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

// 12.12 этап 5: REST endpoint для транзакционных переводов
@RestController
@RequestMapping("/api/transfers")
public class TransferController {

    private final SpringTransferService transferService;

    public TransferController(SpringTransferService transferService) {
        this.transferService = transferService;
    }

    @PostMapping
    public TransferResponse transfer(@Valid @RequestBody TransferRequestDto request) {
        SpringTransferService.CompletedTransfer result = transferService.transfer(
                new AccountNumber(request.fromId()),
                new AccountNumber(request.toId()),
                request.amount()
        );
        return new TransferResponse(
                result.transactionId(),
                result.fromId(),
                result.toId(),
                result.amount(),
                result.commission(),
                result.fromBalance(),
                result.toBalance(),
                "SUCCESS"
        );
    }
}