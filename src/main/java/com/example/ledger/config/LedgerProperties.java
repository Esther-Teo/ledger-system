package com.example.ledger.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

@ConfigurationProperties(prefix = "ledger")
public record LedgerProperties(boolean seedDemoData, List<String> supportedCurrencies) {

    public LedgerProperties {
        supportedCurrencies = supportedCurrencies == null ? List.of() : List.copyOf(supportedCurrencies);
    }

    public boolean supports(String currency) {
        return currency != null && supportedCurrencies.contains(currency.toUpperCase());
    }
}
