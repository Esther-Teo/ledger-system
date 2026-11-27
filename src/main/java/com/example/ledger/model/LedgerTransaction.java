package com.example.ledger.model;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Header of a money movement. The actual debits and credits live in {@link LedgerEntry} rows.
 * Never deleted; the only mutation allowed is flagging a transaction REVERSED.
 *
 * {@code amount}/{@code currency} are on the source side, {@code destinationAmount}/{@code destinationCurrency}
 * on the destination side. They differ when the transfer converts currency.
 */
@Entity
@Table(name = "transactions", indexes = {
        @Index(name = "idx_tx_source", columnList = "sourceAccountId"),
        @Index(name = "idx_tx_destination", columnList = "destinationAccountId"),
        @Index(name = "idx_tx_created", columnList = "createdAt")
})
public class LedgerTransaction {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    /** Client-supplied Idempotency-Key. Unique so the DB rejects duplicates under a race. */
    @Column(unique = true)
    private String idempotencyKey;

    @Column(nullable = false)
    private Long sourceAccountId;

    @Column(nullable = false)
    private Long destinationAccountId;

    @Column(nullable = false, precision = 19, scale = 4)
    private BigDecimal amount;

    @Column(nullable = false, length = 3)
    private String currency;

    @Column(nullable = false, precision = 19, scale = 4)
    private BigDecimal destinationAmount;

    @Column(nullable = false, length = 3)
    private String destinationCurrency;

    /** Rate applied (1 source unit = fxRate destination units). Null for same-currency transfers. */
    @Column(precision = 19, scale = 10)
    private BigDecimal fxRate;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private TransactionType type;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private TransactionStatus status = TransactionStatus.COMPLETED;

    /** For REVERSAL rows: the transaction being reversed. Unique, so a transaction can be reversed only once. */
    @Column(unique = true)
    private UUID reversalOf;

    private String description;

    @Column(nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    protected LedgerTransaction() {}

    public LedgerTransaction(String idempotencyKey, TransactionType type, Long sourceAccountId, Long destinationAccountId,
                             BigDecimal amount, String currency, BigDecimal destinationAmount, String destinationCurrency,
                             BigDecimal fxRate, String description, UUID reversalOf) {
        this.idempotencyKey = idempotencyKey;
        this.type = type;
        this.sourceAccountId = sourceAccountId;
        this.destinationAccountId = destinationAccountId;
        this.amount = amount;
        this.currency = currency;
        this.destinationAmount = destinationAmount;
        this.destinationCurrency = destinationCurrency;
        this.fxRate = fxRate;
        this.description = description;
        this.reversalOf = reversalOf;
    }

    public UUID getId() { return id; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public Long getSourceAccountId() { return sourceAccountId; }
    public Long getDestinationAccountId() { return destinationAccountId; }
    public BigDecimal getAmount() { return amount; }
    public String getCurrency() { return currency; }
    public BigDecimal getDestinationAmount() { return destinationAmount; }
    public String getDestinationCurrency() { return destinationCurrency; }
    public BigDecimal getFxRate() { return fxRate; }
    public TransactionType getType() { return type; }
    public TransactionStatus getStatus() { return status; }
    public UUID getReversalOf() { return reversalOf; }
    public String getDescription() { return description; }
    public Instant getCreatedAt() { return createdAt; }

    public void setStatus(TransactionStatus status) { this.status = status; }
}
