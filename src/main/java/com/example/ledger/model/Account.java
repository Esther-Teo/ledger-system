package com.example.ledger.model;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;

/**
 * A ledger account. {@code balance} is a denormalised running total of its entries
 * (credits minus debits); the entries are the source of truth.
 */
@Entity
@Table(name = "accounts")
public class Account {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String name;

    /** ISO-4217 code, e.g. SGD, USD. */
    @Column(nullable = false, length = 3)
    private String currency;

    /** Never use double/float for money. */
    @Column(nullable = false, precision = 19, scale = 4)
    private BigDecimal balance = BigDecimal.ZERO;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private AccountType type = AccountType.CUSTOMER;

    /** Stable key for system accounts, e.g. FUNDING:SGD or FX:USD. Null for customer accounts. */
    @Column(unique = true)
    private String systemKey;

    @Column(nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    /** Optimistic lock as a second line of defence behind the pessimistic row locks. */
    @Version
    private Long version;

    protected Account() {}

    public Account(String name, String currency, BigDecimal balance) {
        this.name = name;
        this.currency = currency;
        this.balance = balance;
    }

    public static Account system(String systemKey, String name, String currency) {
        Account a = new Account(name, currency, BigDecimal.ZERO);
        a.type = AccountType.SYSTEM;
        a.systemKey = systemKey;
        return a;
    }

    public void debit(BigDecimal amount)  { this.balance = this.balance.subtract(amount); }
    public void credit(BigDecimal amount) { this.balance = this.balance.add(amount); }

    public Long getId() { return id; }
    public String getName() { return name; }
    public String getCurrency() { return currency; }
    public BigDecimal getBalance() { return balance; }
    public AccountType getType() { return type; }
    public String getSystemKey() { return systemKey; }
    public Instant getCreatedAt() { return createdAt; }
    public Long getVersion() { return version; }
}
