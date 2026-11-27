package com.example.ledger.dto;

import jakarta.validation.constraints.*;
import java.math.BigDecimal;

public record TransferRequest(
        @NotNull Long sourceAccountId,
        @NotNull Long destinationAccountId,
        @NotNull @DecimalMin(value = "0.0001", message = "must be greater than zero") BigDecimal amount,
        @Size(max = 255) String description) {
}
