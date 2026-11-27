package com.example.ledger.model;

public enum AccountType {
    /** A real account. Can never go negative. */
    CUSTOMER,
    /** Internal counter-accounts (funding, FX position). May go negative; never usable in API transfers. */
    SYSTEM
}
