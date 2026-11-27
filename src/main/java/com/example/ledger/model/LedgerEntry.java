package com.example.ledger.model;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * One side of a double-entry posting. Exactly one of {@code debit}/{@code credit} is positive.
 * A debit lowers the account balance, a credit raises it. Entries are immutable once written.
 *
 * {@code balanceAfter} is the account's running balance after this entry, which gives each
 * account a statement with a balance at every point in time.
 */
@Entity
@Table(name = "ledger_entries", indexes = {
        @Index(name = "idx_entry_account", columnList = "accountId"),
        @Index(name = "idx_entry_tx", columnList = "transactionId")
})
public class LedgerEntry {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private UUID transactionId;

    @Column(nullable = false)
    private Long accountId;

    @Column(nullable = false, length = 3)
    private String currency;

    @Column(nullable = false, precision = 19, scale = 4)
    private BigDecimal debit;

    @Column(nullable = false, precision = 19, scale = 4)
    private BigDecimal credit;

    @Column(nullable = false, precision = 19, scale = 4)
    private BigDecimal balanceAfter;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    protected LedgerEntry() {}

    public LedgerEntry(UUID transactionId, Long accountId, String currency, boolean isDebit,
                       BigDecimal amount, BigDecimal balanceAfter, Instant createdAt) {
        this.transactionId = transactionId;
        this.accountId = accountId;
        this.currency = currency;
        this.debit = isDebit ? amount : BigDecimal.ZERO;
        this.credit = isDebit ? BigDecimal.ZERO : amount;
        this.balanceAfter = balanceAfter;
        this.createdAt = createdAt;
    }

    public boolean isDebit() { return debit.signum() > 0; }
    public BigDecimal getAmount() { return isDebit() ? debit : credit; }
    /** Credits minus debits: the effect of this entry on the account balance. */
    public BigDecimal getNet() { return credit.subtract(debit); }

    public Long getId() { return id; }
    public UUID getTransactionId() { return transactionId; }
    public Long getAccountId() { return accountId; }
    public String getCurrency() { return currency; }
    public BigDecimal getDebit() { return debit; }
    public BigDecimal getCredit() { return credit; }
    public BigDecimal getBalanceAfter() { return balanceAfter; }
    public Instant getCreatedAt() { return createdAt; }
}
