package com.example.ledger.dto;

import com.example.ledger.model.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** One ledger entry on an account, joined with its transaction: a bank-statement style line. */
public record StatementLine(
        Long entryId, UUID transactionId, Instant createdAt, String direction,
        BigDecimal amount, String currency, BigDecimal balanceAfter,
        TransactionType type, TransactionStatus status, String description,
        Long counterpartyAccountId, boolean reversible) {

    public static StatementLine from(LedgerEntry e, LedgerTransaction t) {
        Long counterparty = t.getSourceAccountId().equals(e.getAccountId())
                ? t.getDestinationAccountId() : t.getSourceAccountId();
        boolean reversible = t.getType() != TransactionType.REVERSAL && t.getStatus() == TransactionStatus.COMPLETED;
        return new StatementLine(e.getId(), t.getId(), e.getCreatedAt(), e.isDebit() ? "DEBIT" : "CREDIT",
                e.getAmount(), e.getCurrency(), e.getBalanceAfter(), t.getType(), t.getStatus(),
                t.getDescription(), counterparty, reversible);
    }
}
