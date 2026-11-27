package com.example.ledger.dto;

import com.example.ledger.model.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record TransactionResponse(
        UUID id, Long sourceAccountId, Long destinationAccountId,
        BigDecimal amount, String currency,
        BigDecimal destinationAmount, String destinationCurrency, BigDecimal fxRate,
        TransactionType type, TransactionStatus status, UUID reversalOf, String description, Instant createdAt) {

    public static TransactionResponse from(LedgerTransaction t) {
        return new TransactionResponse(t.getId(), t.getSourceAccountId(), t.getDestinationAccountId(),
                t.getAmount(), t.getCurrency(), t.getDestinationAmount(), t.getDestinationCurrency(), t.getFxRate(),
                t.getType(), t.getStatus(), t.getReversalOf(), t.getDescription(), t.getCreatedAt());
    }
}
