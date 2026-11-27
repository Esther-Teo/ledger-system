package com.example.ledger.dto;

import jakarta.validation.constraints.*;
import java.math.BigDecimal;

public record ExchangeRateRequest(
        @NotBlank @Pattern(regexp = "^[A-Za-z]{3}$", message = "must be a 3-letter ISO currency code") String baseCurrency,
        @NotBlank @Pattern(regexp = "^[A-Za-z]{3}$", message = "must be a 3-letter ISO currency code") String quoteCurrency,
        @NotNull @DecimalMin(value = "0.0000000001", message = "must be greater than zero") BigDecimal rate) {
}
