package com.example.ledger.model;

public enum TransactionStatus {
    COMPLETED,
    /** Set on the original transaction once a reversal has been posted. */
    REVERSED
}
