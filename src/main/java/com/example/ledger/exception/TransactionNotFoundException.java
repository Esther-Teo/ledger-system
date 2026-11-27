package com.example.ledger.exception;

import java.util.UUID;

public class TransactionNotFoundException extends RuntimeException {
    public TransactionNotFoundException(UUID id) { super("Transaction " + id + " not found"); }
}
