package com.example.ledger;

import com.example.ledger.exception.*;
import com.example.ledger.model.*;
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
import java.util.UUID;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.*;

@SpringBootTest(properties = "ledger.seed-demo-data=false")
class ReversalServiceTest {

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
    void reversalRestoresBothBalancesAndFlagsTheOriginal() {
        Account a = t.account("A", "SGD", "100.00");
        Account b = t.account("B", "SGD", "0.00");
        var original = transactions.transfer(t.transfer(a, b, "40.00"), null);

        var reversal = transactions.reverse(original.getId(), null);

        assertThat(t.balanceOf(a)).isEqualByComparingTo("100.00");
        assertThat(t.balanceOf(b)).isEqualByComparingTo("0.00");
        assertThat(reversal.getType()).isEqualTo(TransactionType.REVERSAL);
        assertThat(reversal.getReversalOf()).isEqualTo(original.getId());
        assertThat(reversal.getSourceAccountId()).isEqualTo(b.getId());
        assertThat(reversal.getDestinationAccountId()).isEqualTo(a.getId());
        assertThat(transactions.get(original.getId()).getStatus()).isEqualTo(TransactionStatus.REVERSED);
    }

    @Test
    void originalTransactionIsKeptAndReversalIsAppended() {
        Account a = t.account("A", "SGD", "100.00");
        Account b = t.account("B", "SGD", "0.00");
        var original = transactions.transfer(t.transfer(a, b, "40.00"), null);
        transactions.reverse(original.getId(), null);

        // opening + transfer + reversal: history is never rewritten
        assertThat(accounts.history(a.getId())).hasSize(3);
        assertThat(accounts.history(b.getId())).hasSize(2);
        // reversal entries are the opposite of the original ones
        var statement = accounts.statement(a.getId());
        assertThat(statement.get(1).direction()).isEqualTo("DEBIT");
        assertThat(statement.get(2).direction()).isEqualTo("CREDIT");
        assertThat(statement.get(2).balanceAfter()).isEqualByComparingTo("100.00");
    }

    @Test
    void aTransactionCanOnlyBeReversedOnce() {
        Account a = t.account("A", "SGD", "100.00");
        Account b = t.account("B", "SGD", "0.00");
        var original = transactions.transfer(t.transfer(a, b, "40.00"), null);
        transactions.reverse(original.getId(), null);

        assertThatThrownBy(() -> transactions.reverse(original.getId(), null))
                .isInstanceOf(TransactionAlreadyReversedException.class);
        assertThat(t.balanceOf(a)).isEqualByComparingTo("100.00");
    }

    @Test
    void aReversalCannotItselfBeReversed() {
        Account a = t.account("A", "SGD", "100.00");
        Account b = t.account("B", "SGD", "0.00");
        var original = transactions.transfer(t.transfer(a, b, "40.00"), null);
        var reversal = transactions.reverse(original.getId(), null);

        assertThatThrownBy(() -> transactions.reverse(reversal.getId(), null))
                .isInstanceOf(InvalidTransferException.class);
    }

    @Test
    void reversalIsRejectedWhenTheMoneyHasAlreadyBeenSpent() {
        Account a = t.account("A", "SGD", "100.00");
        Account b = t.account("B", "SGD", "0.00");
        Account c = t.account("C", "SGD", "0.00");
        var original = transactions.transfer(t.transfer(a, b, "40.00"), null);
        transactions.transfer(t.transfer(b, c, "30.00"), null); // B only has 10 left

        assertThatThrownBy(() -> transactions.reverse(original.getId(), null))
                .isInstanceOf(InsufficientFundsException.class);

        // nothing changed, and the original is still reversible later
        assertThat(t.balanceOf(a)).isEqualByComparingTo("60.00");
        assertThat(t.balanceOf(b)).isEqualByComparingTo("10.00");
        assertThat(transactions.get(original.getId()).getStatus()).isEqualTo(TransactionStatus.COMPLETED);
    }

    @Test
    void reversingAnUnknownTransactionIsNotFound() {
        assertThatThrownBy(() -> transactions.reverse(UUID.randomUUID(), null))
                .isInstanceOf(TransactionNotFoundException.class);
    }

    @Test
    void reversalIsIdempotent() {
        Account a = t.account("A", "SGD", "100.00");
        Account b = t.account("B", "SGD", "0.00");
        var original = transactions.transfer(t.transfer(a, b, "40.00"), null);

        var first = transactions.reverse(original.getId(), "rev-key-1");
        var second = transactions.reverse(original.getId(), "rev-key-1");

        assertThat(second.getId()).isEqualTo(first.getId());
        assertThat(t.balanceOf(a)).isEqualByComparingTo("100.00");
    }

    @Test
    void idempotencyKeyFromAnotherRequestIsRejected() {
        Account a = t.account("A", "SGD", "100.00");
        Account b = t.account("B", "SGD", "0.00");
        var t1 = transactions.transfer(t.transfer(a, b, "10.00"), "shared-key");
        var t2 = transactions.transfer(t.transfer(a, b, "20.00"), null);

        assertThatThrownBy(() -> transactions.reverse(t2.getId(), "shared-key"))
                .isInstanceOf(InvalidTransferException.class);
        assertThat(t1.getId()).isNotNull();
    }

    @Test
    void reversingAnOpeningBalanceTakesTheMoneyBackOut() {
        Account a = t.account("A", "SGD", "100.00");
        var opening = accounts.history(a.getId()).get(0);

        transactions.reverse(opening.getId(), null);

        assertThat(t.balanceOf(a)).isEqualByComparingTo("0.00");
    }

    @Test
    void reversalOfACrossCurrencyTransferUnwindsExactly() {
        rates.setRate("SGD", "USD", new BigDecimal("0.7377"));
        Account sgd = t.account("SGD", "SGD", "100.00");
        Account usd = t.account("USD", "USD", "0.00");
        var original = transactions.transfer(t.transfer(sgd, usd, "33.33"), null);
        var convertedAmount = original.getDestinationAmount();

        var reversal = transactions.reverse(original.getId(), null);

        // the reversal moves back exactly what was credited, not a freshly converted amount
        assertThat(reversal.getAmount()).isEqualByComparingTo(convertedAmount);
        assertThat(reversal.getDestinationAmount()).isEqualByComparingTo("33.33");
        assertThat(t.balanceOf(sgd)).isEqualByComparingTo("100.00");
        assertThat(t.balanceOf(usd)).isEqualByComparingTo("0.00");
        assertThat(entries.findByTransactionId(reversal.getId())).hasSize(4);
    }

    @Test
    void concurrentReversalsOfTheSameTransactionOnlySucceedOnce() throws Exception {
        Account a = t.account("A", "SGD", "100.00");
        Account b = t.account("B", "SGD", "0.00");
        var original = transactions.transfer(t.transfer(a, b, "40.00"), null);

        ExecutorService pool = Executors.newFixedThreadPool(8);
        List<Future<Boolean>> futures = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            futures.add(pool.submit(() -> {
                try {
                    transactions.reverse(original.getId(), null);
                    return true;
                } catch (TransactionAlreadyReversedException | org.springframework.dao.DataIntegrityViolationException e) {
                    return false;
                }
            }));
        }
        long succeeded = 0;
        for (Future<Boolean> f : futures) if (f.get(60, TimeUnit.SECONDS)) succeeded++;
        pool.shutdown();

        assertThat(succeeded).isEqualTo(1);
        assertThat(t.balanceOf(a)).isEqualByComparingTo("100.00");
        assertThat(t.balanceOf(b)).isEqualByComparingTo("0.00");
    }
}
