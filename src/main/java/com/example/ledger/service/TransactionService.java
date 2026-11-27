package com.example.ledger.service;

import com.example.ledger.dto.TransferRequest;
import com.example.ledger.exception.*;
import com.example.ledger.model.*;
import com.example.ledger.repository.AccountRepository;
import com.example.ledger.repository.LedgerEntryRepository;
import com.example.ledger.repository.TransactionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;

@Service
public class TransactionService {

    private final AccountRepository accounts;
    private final TransactionRepository transactions;
    private final LedgerEntryRepository entries;
    private final PostingService posting;
    private final SystemAccounts systemAccounts;
    private final ExchangeRateService exchangeRates;

    public TransactionService(AccountRepository accounts, TransactionRepository transactions,
                              LedgerEntryRepository entries, PostingService posting,
                              SystemAccounts systemAccounts, ExchangeRateService exchangeRates) {
        this.accounts = accounts;
        this.transactions = transactions;
        this.entries = entries;
        this.posting = posting;
        this.systemAccounts = systemAccounts;
        this.exchangeRates = exchangeRates;
    }

    /**
     * Atomically moves money from source to destination, converting currency if the accounts differ.
     *
     * Atomicity:    one @Transactional boundary; balances, transaction and entries commit or roll back together.
     * Concurrency:  every account involved is locked (SELECT ... FOR UPDATE) in id order before any balance is read.
     * Idempotency:  a repeated Idempotency-Key returns the original transaction instead of moving money again.
     * Double-entry: same currency posts 2 entries; cross-currency posts 4, routed through the FX position accounts
     *               so each currency balances on its own.
     */
    @Transactional
    public LedgerTransaction transfer(TransferRequest req, String idempotencyKey) {
        String key = normalize(idempotencyKey);

        if (key != null) {
            Optional<LedgerTransaction> existing = transactions.findByIdempotencyKey(key);
            if (existing.isPresent()) {
                return replayOrReject(existing.get(), req);
            }
        }

        Long sourceId = req.sourceAccountId();
        Long destinationId = req.destinationAccountId();
        if (sourceId.equals(destinationId)) {
            throw new InvalidTransferException("Source and destination accounts must be different");
        }

        // Scalar reads only (no entities loaded), so the locking read below returns fresh balances.
        String sourceCurrency = accounts.findCurrencyById(sourceId).orElseThrow(() -> new AccountNotFoundException(sourceId));
        String destinationCurrency = accounts.findCurrencyById(destinationId).orElseThrow(() -> new AccountNotFoundException(destinationId));

        BigDecimal amount = req.amount();
        Money.requireValidScale(amount, sourceCurrency);

        boolean crossCurrency = !sourceCurrency.equals(destinationCurrency);
        BigDecimal destinationAmount = amount;
        BigDecimal rate = null;
        if (crossCurrency) {
            ExchangeRateService.Conversion conversion = exchangeRates.convert(amount, sourceCurrency, destinationCurrency);
            rate = conversion.rate();
            destinationAmount = conversion.amount();
            if (destinationAmount.signum() <= 0) {
                throw new InvalidTransferException("Amount is too small: it converts to zero " + destinationCurrency);
            }
        }

        Set<Long> toLock = new TreeSet<>(List.of(sourceId, destinationId));
        Long fxSource = null;
        Long fxDestination = null;
        if (crossCurrency) {
            fxSource = systemAccounts.fxId(sourceCurrency);
            fxDestination = systemAccounts.fxId(destinationCurrency);
            toLock.add(fxSource);
            toLock.add(fxDestination);
        }
        Map<Long, Account> locked = posting.lock(toLock);

        if (locked.get(sourceId).getType() != AccountType.CUSTOMER || locked.get(destinationId).getType() != AccountType.CUSTOMER) {
            throw new InvalidTransferException("System accounts cannot be used in transfers");
        }

        List<EntrySpec> specs = new ArrayList<>();
        specs.add(EntrySpec.debit(sourceId, amount, sourceCurrency));
        if (crossCurrency) {
            specs.add(EntrySpec.credit(fxSource, amount, sourceCurrency));
            specs.add(EntrySpec.debit(fxDestination, destinationAmount, destinationCurrency));
        }
        specs.add(EntrySpec.credit(destinationId, destinationAmount, destinationCurrency));

        LedgerTransaction tx = new LedgerTransaction(key, TransactionType.TRANSFER, sourceId, destinationId,
                amount, sourceCurrency, destinationAmount, destinationCurrency, rate, req.description(), null);
        return posting.post(tx, specs, locked);
    }

    /**
     * Reverses a transaction by posting its mirror image: every original entry is repeated with debit and credit
     * swapped, using the ORIGINAL amounts (no re-conversion, so FX transfers unwind exactly). The original is kept
     * and flagged REVERSED.
     *
     * Rules: a reversal cannot be reversed; a transaction can be reversed once (row lock + unique index on
     * reversalOf); the reversal is rejected if it would overdraw a customer account.
     */
    @Transactional
    public LedgerTransaction reverse(UUID transactionId, String idempotencyKey) {
        String key = normalize(idempotencyKey);

        if (key != null) {
            Optional<LedgerTransaction> existing = transactions.findByIdempotencyKey(key);
            if (existing.isPresent()) {
                LedgerTransaction prior = existing.get();
                if (prior.getType() == TransactionType.REVERSAL && transactionId.equals(prior.getReversalOf())) {
                    return prior;
                }
                throw new InvalidTransferException("Idempotency-Key was already used for a different request");
            }
        }

        LedgerTransaction original = transactions.findByIdForUpdate(transactionId)
                .orElseThrow(() -> new TransactionNotFoundException(transactionId));
        if (original.getType() == TransactionType.REVERSAL) {
            throw new InvalidTransferException("A reversal cannot itself be reversed");
        }
        if (original.getStatus() == TransactionStatus.REVERSED) {
            throw new TransactionAlreadyReversedException(transactionId);
        }

        List<LedgerEntry> originalEntries = entries.findByTransactionId(transactionId);
        if (originalEntries.isEmpty()) {
            throw new IllegalStateException("Transaction " + transactionId + " has no entries to reverse");
        }
        Map<Long, Account> locked = posting.lock(originalEntries.stream().map(LedgerEntry::getAccountId).toList());

        List<EntrySpec> specs = originalEntries.stream()
                .map(e -> new EntrySpec(e.getAccountId(), e.isDebit(), e.getAmount(), e.getCurrency()).opposite())
                .toList();

        // Informational only: the amounts are an exact mirror, the rate is shown for readability.
        BigDecimal inverseRate = original.getFxRate() == null ? null
                : BigDecimal.ONE.divide(original.getFxRate(), 10, RoundingMode.HALF_EVEN);

        LedgerTransaction reversal = new LedgerTransaction(key, TransactionType.REVERSAL,
                original.getDestinationAccountId(), original.getSourceAccountId(),
                original.getDestinationAmount(), original.getDestinationCurrency(),
                original.getAmount(), original.getCurrency(),
                inverseRate, "Reversal of " + transactionId, transactionId);

        LedgerTransaction saved = posting.post(reversal, specs, locked);
        original.setStatus(TransactionStatus.REVERSED);
        return saved;
    }

    @Transactional(readOnly = true)
    public LedgerTransaction get(UUID id) {
        return transactions.findById(id).orElseThrow(() -> new TransactionNotFoundException(id));
    }

    private static String normalize(String key) {
        return (key == null || key.isBlank()) ? null : key.trim();
    }

    private LedgerTransaction replayOrReject(LedgerTransaction original, TransferRequest req) {
        boolean samePayload = original.getType() == TransactionType.TRANSFER
                && original.getSourceAccountId().equals(req.sourceAccountId())
                && original.getDestinationAccountId().equals(req.destinationAccountId())
                && original.getAmount().compareTo(req.amount()) == 0
                && Objects.equals(
                    original.getDescription(),
                    req.description()
                );
            if (!samePayload) {
            throw new InvalidTransferException("Idempotency-Key was already used with a different request");
        }
        return original;
    }
}
