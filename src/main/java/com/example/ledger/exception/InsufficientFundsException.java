package com.example.ledger.exception;

public class InsufficientFundsException extends RuntimeException {
    public InsufficientFundsException(Long accountId) {
        super("Account " + accountId + " has insufficient funds");
    }
}
