package com.example.ledger.exception;

public class UnsupportedCurrencyException extends RuntimeException {
    public UnsupportedCurrencyException(String currency) { super("Currency " + currency + " is not supported"); }
}
