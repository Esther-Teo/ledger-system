package com.example.ledger.config;

import com.example.ledger.dto.CreateAccountRequest;
import com.example.ledger.service.AccountService;
import com.example.ledger.service.ExchangeRateService;
import com.example.ledger.service.SystemAccounts;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;

/** Runs at startup: makes sure the system accounts exist, then optionally loads demo data. */
@Component
public class LedgerBootstrap implements ApplicationRunner {

    private final SystemAccounts systemAccounts;
    private final AccountService accounts;
    private final ExchangeRateService rates;
    private final LedgerProperties props;

    public LedgerBootstrap(SystemAccounts systemAccounts, AccountService accounts,
                           ExchangeRateService rates, LedgerProperties props) {
        this.systemAccounts = systemAccounts;
        this.accounts = accounts;
        this.rates = rates;
        this.props = props;
    }

    @Override
    public void run(ApplicationArguments args) {
        systemAccounts.ensureAll();

        if (props.seedDemoData() && accounts.listCustomers().isEmpty()) {
            accounts.create(new CreateAccountRequest("Operating account", "SGD", new BigDecimal("10000.00")));
            accounts.create(new CreateAccountRequest("Payroll account", "SGD", new BigDecimal("2500.00")));
            accounts.create(new CreateAccountRequest("Vendor account", "SGD", BigDecimal.ZERO));
            accounts.create(new CreateAccountRequest("USD treasury", "USD", new BigDecimal("5000.00")));

            rates.setRate("SGD", "USD", new BigDecimal("0.74"));
            rates.setRate("SGD", "EUR", new BigDecimal("0.68"));
            rates.setRate("USD", "EUR", new BigDecimal("0.92"));
            rates.setRate("SGD", "JPY", new BigDecimal("110.50"));
        }
    }
}
