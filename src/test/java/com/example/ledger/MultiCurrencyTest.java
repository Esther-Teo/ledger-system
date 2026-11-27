package com.example.ledger;

import com.example.ledger.exception.ExchangeRateNotFoundException;
import com.example.ledger.exception.InvalidTransferException;
import com.example.ledger.model.Account;
import com.example.ledger.model.LedgerEntry;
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
import java.util.Map;
import java.util.concurrent.*;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.*;

@SpringBootTest(properties = "ledger.seed-demo-data=false")
class MultiCurrencyTest {

    @Autowired AccountService accounts;
    @Autowired TransactionService transactions;
    @Autowired ExchangeRateService rates;
    @Autowired LedgerEntryRepository entries;

    TestSupport t;

    @BeforeEach
    void setUp() {
        t = new TestSupport(accounts, transactions, rates);
        rates.setRate("SGD", "USD", new BigDecimal("0.75"));
        rates.setRate("USD", "JPY", new BigDecimal("150"));
    }

    private BigDecimal systemBalance(String key) {
        return accounts.listSystem().stream().filter(a -> a.getSystemKey().equals(key))
                .findFirst().orElseThrow().getBalance();
    }

    @Test
    void crossCurrencyTransferDebitsSourceAndCreditsConvertedAmount() {
        Account sgd = t.account("SGD acct", "SGD", "200.00");
        Account usd = t.account("USD acct", "USD", "0.00");

        var tx = transactions.transfer(t.transfer(sgd, usd, "100.00"), null);

        assertThat(t.balanceOf(sgd)).isEqualByComparingTo("100.00");
        assertThat(t.balanceOf(usd)).isEqualByComparingTo("75.00");
        assertThat(tx.getAmount()).isEqualByComparingTo("100.00");
        assertThat(tx.getCurrency()).isEqualTo("SGD");
        assertThat(tx.getDestinationAmount()).isEqualByComparingTo("75.00");
        assertThat(tx.getDestinationCurrency()).isEqualTo("USD");
        assertThat(tx.getFxRate()).isEqualByComparingTo("0.75");
    }

    @Test
    void crossCurrencyTransferPostsFourEntriesThatBalanceInEachCurrency() {
        Account sgd = t.account("SGD acct", "SGD", "200.00");
        Account usd = t.account("USD acct", "USD", "0.00");

        var tx = transactions.transfer(t.transfer(sgd, usd, "100.00"), null);

        List<LedgerEntry> postings = entries.findByTransactionId(tx.getId());
        assertThat(postings).hasSize(4);
        Map<String, BigDecimal> netByCurrency = postings.stream()
                .collect(Collectors.groupingBy(LedgerEntry::getCurrency,
                        Collectors.reducing(BigDecimal.ZERO, LedgerEntry::getNet, BigDecimal::add)));
        assertThat(netByCurrency.get("SGD")).isEqualByComparingTo("0");
        assertThat(netByCurrency.get("USD")).isEqualByComparingTo("0");
    }

    @Test
    void fxPositionAccountsAbsorbTheCurrencyLegs() {
        BigDecimal sgdBefore = systemBalance("FX:SGD");
        BigDecimal usdBefore = systemBalance("FX:USD");
        Account sgd = t.account("SGD acct", "SGD", "200.00");
        Account usd = t.account("USD acct", "USD", "0.00");

        transactions.transfer(t.transfer(sgd, usd, "100.00"), null);

        // the bank received 100 SGD and paid out 75 USD
        assertThat(systemBalance("FX:SGD").subtract(sgdBefore)).isEqualByComparingTo("100.00");
        assertThat(systemBalance("FX:USD").subtract(usdBefore)).isEqualByComparingTo("-75.00");
    }

    @Test
    void convertedAmountIsRoundedToTheDestinationCurrencyPrecision() {
        Account usd = t.account("USD acct", "USD", "100.00");
        Account jpy = t.account("JPY acct", "JPY", "0");

        var tx = transactions.transfer(t.transfer(usd, jpy, "10.01"), null);

        // 10.01 * 150 = 1501.5 -> 1502 (half-even rounds to the even neighbour)
        assertThat(tx.getDestinationAmount()).isEqualByComparingTo("1502");
        assertThat(t.balanceOf(jpy)).isEqualByComparingTo("1502");
    }

    @Test
    void inverseRateIsUsedWhenOnlyTheOppositePairExists() {
        rates.setRate("MYR", "GBP", new BigDecimal("0.20"));
        Account gbp = t.account("GBP acct", "GBP", "10.00");
        Account myr = t.account("MYR acct", "MYR", "0.00");

        transactions.transfer(t.transfer(gbp, myr, "1.00"), null); // 1 GBP = 5 MYR via 1 / 0.20

        assertThat(t.balanceOf(myr)).isEqualByComparingTo("5.00");
    }

    @Test
    void transferIsRejectedWhenNoRateExists() {
        Account aud = t.account("AUD acct", "AUD", "100.00");
        Account eur = t.account("EUR acct", "EUR", "0.00");

        assertThatThrownBy(() -> transactions.transfer(t.transfer(aud, eur, "10.00"), null))
                .isInstanceOf(ExchangeRateNotFoundException.class);
        assertThat(t.balanceOf(aud)).isEqualByComparingTo("100.00");
    }

    @Test
    void transferThatConvertsToZeroIsRejected() {
        rates.setRate("JPY", "SGD", new BigDecimal("0.004")); // 1 JPY = 0.004 SGD, which rounds to 0.00 SGD
        Account jpy = t.account("JPY acct", "JPY", "10");
        Account sgd = t.account("SGD acct", "SGD", "0.00");

        assertThatThrownBy(() -> transactions.transfer(t.transfer(jpy, sgd, "1"), null))
                .isInstanceOf(InvalidTransferException.class)
                .hasMessageContaining("too small");
        assertThat(t.balanceOf(jpy)).isEqualByComparingTo("10");
    }

    @Test
    void theRateAppliedIsFixedAtTransferTimeAndLaterRateChangesDoNotAffectHistory() {
        Account sgd = t.account("SGD acct", "SGD", "200.00");
        Account usd = t.account("USD acct", "USD", "0.00");
        var tx = transactions.transfer(t.transfer(sgd, usd, "100.00"), null);

        rates.setRate("SGD", "USD", new BigDecimal("0.50"));

        assertThat(transactions.get(tx.getId()).getFxRate()).isEqualByComparingTo("0.75");
        assertThat(transactions.get(tx.getId()).getDestinationAmount()).isEqualByComparingTo("75.00");
    }

    @Test
    void sameCurrencyTransfersStillPostTwoEntriesAndNoRate() {
        Account a = t.account("A", "SGD", "10.00");
        Account b = t.account("B", "SGD", "0.00");

        var tx = transactions.transfer(t.transfer(a, b, "5.00"), null);

        assertThat(entries.findByTransactionId(tx.getId())).hasSize(2);
        assertThat(tx.getFxRate()).isNull();
    }

    @Test
    void concurrentCrossCurrencyTransfersStayConsistent() throws Exception {
        Account sgd = t.account("SGD acct", "SGD", "1000.00");
        Account usd = t.account("USD acct", "USD", "0.00");
        int n = 40;

        ExecutorService pool = Executors.newFixedThreadPool(10);
        List<Future<?>> futures = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            futures.add(pool.submit(() -> transactions.transfer(t.transfer(sgd, usd, "10.00"), null)));
        }
        for (Future<?> f : futures) f.get(60, TimeUnit.SECONDS);
        pool.shutdown();

        assertThat(t.balanceOf(sgd)).isEqualByComparingTo("600.00");
        assertThat(t.balanceOf(usd)).isEqualByComparingTo("300.00"); // 40 x 7.50
    }
}
