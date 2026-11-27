package com.example.ledger;

import com.example.ledger.dto.TransferRequest;
import com.example.ledger.exception.*;
import com.example.ledger.model.Account;
import com.example.ledger.repository.LedgerEntryRepository;
import com.example.ledger.service.AccountService;
import com.example.ledger.service.ExchangeRateService;
import com.example.ledger.service.TransactionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.*;

@SpringBootTest(properties = "ledger.seed-demo-data=false")
class TransactionServiceTest {

    @Autowired AccountService accounts;
    @Autowired TransactionService transactions;
    @Autowired ExchangeRateService rates;
    @Autowired LedgerEntryRepository entries;

    TestSupport t;

    @BeforeEach
    void setUp() {
        t = new TestSupport(accounts, transactions, rates);
    }

    @Test
    void transferMovesMoneyBetweenAccounts() {
        Account a = t.account("A", "SGD", "100.00");
        Account b = t.account("B", "SGD", "0.00");

        transactions.transfer(t.transfer(a, b, "40.00"), null);

        assertThat(t.balanceOf(a)).isEqualByComparingTo("60.00");
        assertThat(t.balanceOf(b)).isEqualByComparingTo("40.00");
        // opening balance + the transfer
        assertThat(accounts.history(a.getId())).hasSize(2);
        assertThat(accounts.history(b.getId())).hasSize(1);
    }

    @Test
    void openingBalanceIsPostedAsABalancedTransaction() {
        Account a = t.account("A", "SGD", "100.00");

        var history = accounts.history(a.getId());
        assertThat(history).hasSize(1);
        var opening = history.get(0);
        assertThat(opening.getType().name()).isEqualTo("OPENING");

        var postings = entries.findByTransactionId(opening.getId());
        assertThat(postings).hasSize(2);
        BigDecimal net = postings.stream().map(e -> e.getNet()).reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(net).isEqualByComparingTo("0");
    }

    @Test
    void everyTransferWritesTwoBalancedEntriesWithRunningBalances() {
        Account a = t.account("A", "SGD", "100.00");
        Account b = t.account("B", "SGD", "0.00");

        var tx = transactions.transfer(t.transfer(a, b, "30.00"), null);

        var postings = entries.findByTransactionId(tx.getId());
        assertThat(postings).hasSize(2);
        var debit = postings.stream().filter(e -> e.isDebit()).findFirst().orElseThrow();
        var credit = postings.stream().filter(e -> !e.isDebit()).findFirst().orElseThrow();
        assertThat(debit.getAccountId()).isEqualTo(a.getId());
        assertThat(debit.getBalanceAfter()).isEqualByComparingTo("70.00");
        assertThat(credit.getAccountId()).isEqualTo(b.getId());
        assertThat(credit.getBalanceAfter()).isEqualByComparingTo("30.00");
    }

    @Test
    void insufficientFundsIsRejectedAndNothingChanges() {
        Account a = t.account("A", "SGD", "10.00");
        Account b = t.account("B", "SGD", "0.00");

        assertThatThrownBy(() -> transactions.transfer(t.transfer(a, b, "10.01"), null))
                .isInstanceOf(InsufficientFundsException.class);

        assertThat(t.balanceOf(a)).isEqualByComparingTo("10.00");
        assertThat(t.balanceOf(b)).isEqualByComparingTo("0.00");
        assertThat(accounts.history(a.getId())).hasSize(1); // only the opening balance
        assertThat(accounts.history(b.getId())).isEmpty();
    }

    @Test
    void sameIdempotencyKeyDoesNotTransferTwice() {
        Account a = t.account("A", "SGD", "100.00");
        Account b = t.account("B", "SGD", "0.00");

        var first = transactions.transfer(t.transfer(a, b, "25.00"), "svc-key-1");
        var second = transactions.transfer(t.transfer(a, b, "25.00"), "svc-key-1");

        assertThat(second.getId()).isEqualTo(first.getId());
        assertThat(t.balanceOf(a)).isEqualByComparingTo("75.00");
        assertThat(t.balanceOf(b)).isEqualByComparingTo("25.00");
    }

    @Test
    void reusingKeyWithDifferentPayloadIsRejected() {
        Account a = t.account("A", "SGD", "100.00");
        Account b = t.account("B", "SGD", "0.00");

        transactions.transfer(t.transfer(a, b, "25.00"), "svc-key-2");

        assertThatThrownBy(() -> transactions.transfer(t.transfer(a, b, "30.00"), "svc-key-2"))
                .isInstanceOf(InvalidTransferException.class);
    }

    @Test
    void sameAccountTransferIsRejected() {
        Account a = t.account("A", "SGD", "100.00");

        assertThatThrownBy(() -> transactions.transfer(t.transfer(a, a, "10.00"), null))
                .isInstanceOf(InvalidTransferException.class);
        assertThat(t.balanceOf(a)).isEqualByComparingTo("100.00");
    }

    @Test
    void unknownAccountIsRejected() {
        Account a = t.account("A", "SGD", "100.00");
        var req = new TransferRequest(a.getId(), 999_999L, new BigDecimal("1.00"), null);

        assertThatThrownBy(() -> transactions.transfer(req, null)).isInstanceOf(AccountNotFoundException.class);
        assertThat(t.balanceOf(a)).isEqualByComparingTo("100.00");
    }

    @Test
    void tooManyDecimalPlacesForTheCurrencyIsRejected() {
        Account a = t.account("A", "SGD", "100.00");
        Account b = t.account("B", "SGD", "0.00");

        assertThatThrownBy(() -> transactions.transfer(t.transfer(a, b, "1.005"), null))
                .isInstanceOf(InvalidTransferException.class)
                .hasMessageContaining("decimal");
    }

    @Test
    void systemAccountsCannotBeUsedInTransfers() {
        Account customer = t.account("A", "SGD", "100.00");
        Account funding = accounts.listSystem().stream()
                .filter(a -> a.getSystemKey().equals("FUNDING:SGD")).findFirst().orElseThrow();

        // Trying to pull money out of the funding account would mint money from nothing.
        var req = new TransferRequest(funding.getId(), customer.getId(), new BigDecimal("1000000"), null);
        assertThatThrownBy(() -> transactions.transfer(req, null)).isInstanceOf(InvalidTransferException.class);
    }

    @Test
    void unsupportedCurrencyCannotBeUsedToOpenAnAccount() {
        assertThatThrownBy(() -> t.account("X", "CHF", "0"))
                .isInstanceOf(UnsupportedCurrencyException.class);
    }

    @Test
    void concurrentTransfersDoNotLoseUpdates() throws Exception {
        Account a = t.account("A", "SGD", "1000.00");
        Account b = t.account("B", "SGD", "0.00");
        int n = 50;

        ExecutorService pool = Executors.newFixedThreadPool(10);
        List<Future<?>> futures = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            futures.add(pool.submit(() -> transactions.transfer(t.transfer(a, b, "10.00"), null)));
        }
        for (Future<?> f : futures) f.get(60, TimeUnit.SECONDS);
        pool.shutdown();

        assertThat(t.balanceOf(a)).isEqualByComparingTo("500.00");
        assertThat(t.balanceOf(b)).isEqualByComparingTo("500.00");
        assertThat(accounts.history(a.getId())).hasSize(n + 1); // + opening balance
    }

    @Test
    void concurrentTransfersCannotOverdrawAnAccount() throws Exception {
        Account a = t.account("A", "SGD", "100.00");
        Account b = t.account("B", "SGD", "0.00");

        ExecutorService pool = Executors.newFixedThreadPool(10);
        List<Future<Boolean>> futures = new ArrayList<>();
        for (int i = 0; i < 20; i++) { // 20 x 10 = 200 requested, only 100 available
            futures.add(pool.submit(() -> {
                try {
                    transactions.transfer(t.transfer(a, b, "10.00"), null);
                    return true;
                } catch (InsufficientFundsException e) {
                    return false;
                }
            }));
        }
        long succeeded = 0;
        for (Future<Boolean> f : futures) if (f.get(60, TimeUnit.SECONDS)) succeeded++;
        pool.shutdown();

        assertThat(succeeded).isEqualTo(10);
        assertThat(t.balanceOf(a)).isEqualByComparingTo("0.00");
        assertThat(t.balanceOf(b)).isEqualByComparingTo("100.00");
    }

    @Test
    void opposingConcurrentTransfersDoNotDeadlock() throws Exception {
        Account a = t.account("A", "SGD", "1000.00");
        Account b = t.account("B", "SGD", "1000.00");

        ExecutorService pool = Executors.newFixedThreadPool(10);
        List<Future<?>> futures = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            boolean forward = i % 2 == 0;
            futures.add(pool.submit(() -> transactions.transfer(
                    forward ? t.transfer(a, b, "5.00") : t.transfer(b, a, "5.00"), null)));
        }
        for (Future<?> f : futures) f.get(60, TimeUnit.SECONDS);
        pool.shutdown();

        assertThat(t.balanceOf(a).add(t.balanceOf(b))).isEqualByComparingTo("2000.00");
    }
}
