package bank;

// 28.11 этап 4: результат обработки одной заявки с причиной отказа
public record TransferResult(
        long orderId,
        TransferOrderStatus status,
        String reason
) {
}