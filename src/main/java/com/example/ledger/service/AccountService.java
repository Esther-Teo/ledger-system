package com.example.ledger.service;

import com.example.ledger.config.LedgerProperties;
import com.example.ledger.dto.CreateAccountRequest;
import com.example.ledger.dto.StatementLine;
import com.example.ledger.exception.AccountNotFoundException;
import com.example.ledger.exception.UnsupportedCurrencyException;
import com.example.ledger.model.*;
import com.example.ledger.repository.AccountRepository;
import com.example.ledger.repository.LedgerEntryRepository;
import com.example.ledger.repository.TransactionRepository;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class AccountService {

    private final AccountRepository accounts;
    private final TransactionRepository transactions;
    private final LedgerEntryRepository entries;
    private final PostingService posting;
    private final LedgerProperties props;

    public AccountService(AccountRepository accounts, TransactionRepository transactions,
                          LedgerEntryRepository entries, PostingService posting, LedgerProperties props) {
        this.accounts = accounts;
        this.transactions = transactions;
        this.entries = entries;
        this.posting = posting;
        this.props = props;
    }

    /** Creates a customer account. A positive opening balance is posted as a real, balanced transaction. */
    @Transactional
    public Account create(CreateAccountRequest req) {
        String currency = req.currency().toUpperCase();
        if (!props.supports(currency)) throw new UnsupportedCurrencyException(currency);
        BigDecimal initial = req.initialBalance();
        Money.requireValidScale(initial, currency);

        Account account = accounts.save(new Account(req.name().trim(), currency, BigDecimal.ZERO));
        if (initial.signum() > 0) {
            posting.postOpeningBalance(account, initial);
        }
        return account;
    }

    @Transactional(readOnly = true)
    public Account get(Long id) {
        return accounts.findById(id).orElseThrow(() -> new AccountNotFoundException(id));
    }

    @Transactional(readOnly = true)
    public List<Account> listCustomers() {
        return accounts.findByTypeOrderByIdAsc(AccountType.CUSTOMER);
    }

    @Transactional(readOnly = true)
    public List<Account> listSystem() {
        return accounts.findByTypeOrderByIdAsc(AccountType.SYSTEM);
    }

    @Transactional(readOnly = true)
    public List<Account> listAll() {
        return accounts.findAll(Sort.by("id"));
    }

    /** Transactions touching the account, oldest first. */
    @Transactional(readOnly = true)
    public List<LedgerTransaction> history(Long accountId) {
        get(accountId); // 404 if the account does not exist
        return transactions.findHistoryByAccountId(accountId);
    }

    /** Entry-level view with running balance, oldest first. */
    @Transactional(readOnly = true)
    public List<StatementLine> statement(Long accountId) {
        get(accountId);
        List<LedgerEntry> list = entries.findByAccountIdOrderByIdAsc(accountId);
        List<UUID> txIds = list.stream().map(LedgerEntry::getTransactionId).distinct().toList();
        Map<UUID, LedgerTransaction> byId = transactions.findAllById(txIds).stream()
                .collect(Collectors.toMap(LedgerTransaction::getId, Function.identity()));
        return list.stream().map(e -> StatementLine.from(e, byId.get(e.getTransactionId()))).toList();
    }
}
