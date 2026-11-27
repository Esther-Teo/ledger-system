package com.example.ledger.exception;

import java.util.UUID;

public class TransactionAlreadyReversedException extends RuntimeException {
    public TransactionAlreadyReversedException(UUID id) { super("Transaction " + id + " has already been reversed"); }
}
