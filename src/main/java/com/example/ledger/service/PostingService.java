package com.example.ledger.service;

import com.example.ledger.exception.AccountNotFoundException;
import com.example.ledger.exception.InsufficientFundsException;
import com.example.ledger.model.*;
import com.example.ledger.repository.AccountRepository;
import com.example.ledger.repository.LedgerEntryRepository;
import com.example.ledger.repository.TransactionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * The only place that changes balances. Everything else (transfers, reversals, opening balances)
 * describes WHAT to post; this class applies it consistently.
 *
 * Methods require an already-open transaction (MANDATORY) so callers decide the atomic boundary.
 */
@Service
public class PostingService {

    private final AccountRepository accounts;
    private final TransactionRepository transactions;
    private final LedgerEntryRepository entries;
    private final SystemAccounts systemAccounts;

    public PostingService(AccountRepository accounts, TransactionRepository transactions,
                          LedgerEntryRepository entries, SystemAccounts systemAccounts) {
        this.accounts = accounts;
        this.transactions = transactions;
        this.entries = entries;
        this.systemAccounts = systemAccounts;
    }

    /** SELECT ... FOR UPDATE on all given accounts, in id order. Fails if any account does not exist. */
    @Transactional(propagation = Propagation.MANDATORY)
    public Map<Long, Account> lock(Collection<Long> accountIds) {
        Set<Long> ids = new TreeSet<>(accountIds);
        Map<Long, Account> locked = accounts.findAllByIdForUpdate(ids).stream()
                .collect(Collectors.toMap(Account::getId, Function.identity()));
        for (Long id : ids) {
            if (!locked.containsKey(id)) throw new AccountNotFoundException(id);
        }
        return locked;
    }

    /** Funds a new account from the currency's funding account (money entering the system). */
    @Transactional(propagation = Propagation.MANDATORY)
    public LedgerTransaction postOpeningBalance(Account account, BigDecimal amount) {
        String currency = account.getCurrency();
        Long fundingId = systemAccounts.fundingId(currency);
        Map<Long, Account> locked = lock(List.of(fundingId, account.getId()));

        LedgerTransaction tx = new LedgerTransaction(null, TransactionType.OPENING, fundingId, account.getId(),
                amount, currency, amount, currency, null, "Opening balance", null);
        return post(tx, List.of(
                EntrySpec.debit(fundingId, amount, currency),
                EntrySpec.credit(account.getId(), amount, currency)), locked);
    }

    /**
     * Applies the entries to the (already locked) accounts and persists the transaction and its entries.
     * Rules enforced here, for every kind of transaction:
     *  - the entries balance to zero within each currency (double-entry)
     *  - an entry's currency matches its account's currency
     *  - a customer account never ends up negative
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public LedgerTransaction post(LedgerTransaction tx, List<EntrySpec> specs, Map<Long, Account> locked) {
        requireBalanced(specs);

        record Applied(EntrySpec spec, BigDecimal balanceAfter) {}
        List<Applied> applied = new ArrayList<>();
        Set<Long> seen = new HashSet<>();

        for (EntrySpec spec : specs) {
            Account account = locked.get(spec.accountId());
            if (account == null) throw new IllegalStateException("Account " + spec.accountId() + " was not locked");
            if (!seen.add(spec.accountId())) throw new IllegalStateException("Account appears twice in one posting");
            if (!account.getCurrency().equals(spec.currency())) {
                throw new IllegalStateException("Entry currency " + spec.currency() + " != account currency "
                        + account.getCurrency() + " for account " + account.getId());
            }
            if (spec.debit()) account.debit(spec.amount()); else account.credit(spec.amount());
            applied.add(new Applied(spec, account.getBalance()));
        }

        for (Applied a : applied) {
            Account account = locked.get(a.spec().accountId());
            if (account.getType() == AccountType.CUSTOMER && account.getBalance().signum() < 0) {
                throw new InsufficientFundsException(account.getId());
            }
        }

        // Flush now so unique-key violations (idempotency key, reversal target) surface inside this transaction.
        LedgerTransaction saved = transactions.saveAndFlush(tx);
        for (Applied a : applied) {
            entries.save(new LedgerEntry(saved.getId(), a.spec().accountId(), a.spec().currency(),
                    a.spec().debit(), a.spec().amount(), a.balanceAfter(), saved.getCreatedAt()));
        }
        return saved;
    }

    private static void requireBalanced(List<EntrySpec> specs) {
        Map<String, BigDecimal> net = new HashMap<>();
        for (EntrySpec s : specs) {
            if (s.amount().signum() <= 0) throw new IllegalStateException("Entry amounts must be positive");
            net.merge(s.currency(), s.debit() ? s.amount().negate() : s.amount(), BigDecimal::add);
        }
        net.forEach((currency, sum) -> {
            if (sum.signum() != 0) throw new IllegalStateException("Unbalanced posting in " + currency + ": " + sum);
        });
    }
}
