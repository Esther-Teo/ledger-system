package com.example.ledger.model;

public enum TransactionType {
    /** Initial funding of an account, posted from the currency's funding account. */
    OPENING,
    TRANSFER,
    /** Mirror image of an earlier transaction. */
    REVERSAL
}
