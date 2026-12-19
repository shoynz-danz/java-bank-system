package bank.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;

// 12.12 этап 5: входной DTO перевода
public record TransferRequestDto(
        @NotBlank(message = "Номер отправителя обязателен")
        @Pattern(regexp = "\\d{10}", message = "Номер отправителя должен содержать ровно 10 цифр")
        String fromId,

        @NotBlank(message = "Номер получателя обязателен")
        @Pattern(regexp = "\\d{10}", message = "Номер получателя должен содержать ровно 10 цифр")
        String toId,

        @NotNull(message = "Сумма перевода обязательна")
        @Positive(message = "Сумма перевода должна быть больше 0")
        Double amount
) {
}