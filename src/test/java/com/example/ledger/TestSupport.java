package com.example.ledger;

import com.example.ledger.dto.CreateAccountRequest;
import com.example.ledger.dto.TransferRequest;
import com.example.ledger.model.Account;
import com.example.ledger.service.AccountService;
import com.example.ledger.service.ExchangeRateService;
import com.example.ledger.service.TransactionService;

import java.math.BigDecimal;

/** Small helpers so tests read as scenarios. */
class TestSupport {

    final AccountService accounts;
    final TransactionService transactions;
    final ExchangeRateService rates;

    TestSupport(AccountService accounts, TransactionService transactions, ExchangeRateService rates) {
        this.accounts = accounts;
        this.transactions = transactions;
        this.rates = rates;
    }

    Account account(String name, String currency, String balance) {
        return accounts.create(new CreateAccountRequest(name, currency, new BigDecimal(balance)));
    }

    TransferRequest transfer(Account from, Account to, String amount) {
        return new TransferRequest(from.getId(), to.getId(), new BigDecimal(amount), null);
    }

    BigDecimal balanceOf(Account a) {
        return accounts.get(a.getId()).getBalance();
    }
}
