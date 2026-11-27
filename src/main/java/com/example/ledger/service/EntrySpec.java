package com.example.ledger.service;

import java.math.BigDecimal;

/** A debit or credit to be posted. Debits lower an account's balance, credits raise it. */
public record EntrySpec(Long accountId, boolean debit, BigDecimal amount, String currency) {

    public static EntrySpec debit(Long accountId, BigDecimal amount, String currency) {
        return new EntrySpec(accountId, true, amount, currency);
    }

    public static EntrySpec credit(Long accountId, BigDecimal amount, String currency) {
        return new EntrySpec(accountId, false, amount, currency);
    }

    public EntrySpec opposite() {
        return new EntrySpec(accountId, !debit, amount, currency);
    }
}
