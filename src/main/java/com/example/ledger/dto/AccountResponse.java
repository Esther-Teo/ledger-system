package com.example.ledger.dto;

import com.example.ledger.model.Account;
import com.example.ledger.model.AccountType;
import java.math.BigDecimal;

public record AccountResponse(Long id, String name, String currency, BigDecimal balance, AccountType type) {
    public static AccountResponse from(Account a) {
        return new AccountResponse(a.getId(), a.getName(), a.getCurrency(), a.getBalance(), a.getType());
    }
}
