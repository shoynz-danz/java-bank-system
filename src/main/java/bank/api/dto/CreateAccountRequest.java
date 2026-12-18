package bank.api.dto;

import bank.AccountType;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

// 12.12 этап 3: входной DTO для создания счёта (без поля внутреннего ID)
public record CreateAccountRequest(
        @NotBlank(message = "Номер счёта обязателен")
        @Pattern(regexp = "\\d{10}", message = "Номер счёта должен содержать ровно 10 цифр")
        String number,

        @NotBlank(message = "Имя владельца не может быть пустым")
        String owner,

        @NotNull(message = "Тип счёта обязателен (DEBIT, SAVINGS, CREDIT)")
        AccountType type,

        @NotNull(message = "Начальный баланс обязателен")
        @DecimalMin(value = "0.0", inclusive = true, message = "Начальный баланс не может быть отрицательным")
        Double initialBalance
) {
}

