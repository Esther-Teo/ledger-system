package com.example.ledger.dto;

import com.example.ledger.model.ExchangeRate;
import java.math.BigDecimal;
import java.time.Instant;

public record ExchangeRateResponse(Long id, String baseCurrency, String quoteCurrency, BigDecimal rate, Instant effectiveAt) {
    public static ExchangeRateResponse from(ExchangeRate r) {
        return new ExchangeRateResponse(r.getId(), r.getBaseCurrency(), r.getQuoteCurrency(), r.getRate(), r.getEffectiveAt());
    }
}
