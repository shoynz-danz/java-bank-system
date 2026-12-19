package bank.api.dto;

// 12.12 этап 5: выходной DTO успешного перевода
public record TransferResponse(
        Long transactionId,
        String fromId,
        String toId,
        double amount,
        double commission,
        double fromBalance,
        double toBalance,
        String status
) {
}