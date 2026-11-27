package com.example.ledger.service;

import com.example.ledger.config.LedgerProperties;
import com.example.ledger.exception.UnsupportedCurrencyException;
import com.example.ledger.model.Account;
import com.example.ledger.repository.AccountRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Internal counter-accounts, one pair per supported currency:
 *  - FUNDING:XXX  the other side of opening balances (money entering the system)
 *  - FX:XXX       the other side of currency conversions (the bank's position in that currency)
 * Because every transaction balances per currency, the sum of all balances in a currency is always zero.
 */
@Component
public class SystemAccounts {

    private final AccountRepository accounts;
    private final LedgerProperties props;
    private final Map<String, Long> idCache = new ConcurrentHashMap<>();

    public SystemAccounts(AccountRepository accounts, LedgerProperties props) {
        this.accounts = accounts;
        this.props = props;
    }

    static String fundingKey(String currency) { return "FUNDING:" + currency; }
    static String fxKey(String currency)      { return "FX:" + currency; }

    /** Idempotent. Called once at startup. With several instances, create these rows in a migration instead. */
    @Transactional
    public void ensureAll() {
        for (String currency : props.supportedCurrencies()) {
            ensure(fundingKey(currency), "Funding (" + currency + ")", currency);
            ensure(fxKey(currency), "FX position (" + currency + ")", currency);
        }
    }

    private void ensure(String key, String name, String currency) {
        if (accounts.findBySystemKey(key).isEmpty()) {
            accounts.save(Account.system(key, name, currency));
        }
    }

    public Long fundingId(String currency) { return idFor(fundingKey(currency), currency); }

    public Long fxId(String currency) { return idFor(fxKey(currency), currency); }

    private Long idFor(String key, String currency) {
        Long cached = idCache.get(key);
        if (cached != null) return cached;
        Long id = accounts.findIdBySystemKey(key).orElseThrow(() -> new UnsupportedCurrencyException(currency));
        idCache.put(key, id);
        return id;
    }
}
