package com.example.ledger.exception;

/** Business-rule violation: same account, currency mismatch (until FX is built), key reuse with different payload... */
public class InvalidTransferException extends RuntimeException {
    public InvalidTransferException(String msg) { super(msg); }
}
