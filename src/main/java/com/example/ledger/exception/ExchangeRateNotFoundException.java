package com.example.ledger.exception;

public class ExchangeRateNotFoundException extends RuntimeException {
    public ExchangeRateNotFoundException(String from, String to) {
        super("No exchange rate available for " + from + " -> " + to);
    }
}
