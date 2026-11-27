package com.example.ledger.model;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;

/** 1 unit of {@code baseCurrency} = {@code rate} units of {@code quoteCurrency}. New rates are appended, never edited. */
@Entity
@Table(name = "exchange_rates", indexes = @Index(name = "idx_rate_pair", columnList = "baseCurrency,quoteCurrency,effectiveAt"))
public class ExchangeRate {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 3)
    private String baseCurrency;

    @Column(nullable = false, length = 3)
    private String quoteCurrency;

    @Column(nullable = false, precision = 19, scale = 10)
    private BigDecimal rate;

    @Column(nullable = false, updatable = false)
    private Instant effectiveAt = Instant.now();

    protected ExchangeRate() {}

    public ExchangeRate(String baseCurrency, String quoteCurrency, BigDecimal rate) {
        this.baseCurrency = baseCurrency;
        this.quoteCurrency = quoteCurrency;
        this.rate = rate;
    }

    public Long getId() { return id; }
    public String getBaseCurrency() { return baseCurrency; }
    public String getQuoteCurrency() { return quoteCurrency; }
    public BigDecimal getRate() { return rate; }
    public Instant getEffectiveAt() { return effectiveAt; }
}
