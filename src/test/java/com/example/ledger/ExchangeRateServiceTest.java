package com.example.ledger;

import com.example.ledger.config.LedgerProperties;
import com.example.ledger.exception.ExchangeRateNotFoundException;
import com.example.ledger.exception.InvalidTransferException;
import com.example.ledger.exception.UnsupportedCurrencyException;
import com.example.ledger.model.ExchangeRate;
import com.example.ledger.repository.ExchangeRateRepository;
import com.example.ledger.service.ExchangeRateService;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Pure unit test: no Spring context, repository mocked. */
class ExchangeRateServiceTest {

    private final ExchangeRateRepository repo = mock(ExchangeRateRepository.class);
    private final ExchangeRateService service = new ExchangeRateService(repo,
            new LedgerProperties(false, List.of("SGD", "USD", "JPY")));

    private void rate(String base, String quote, String value) {
        when(repo.findFirstByBaseCurrencyAndQuoteCurrencyOrderByEffectiveAtDescIdDesc(base, quote))
                .thenReturn(Optional.of(new ExchangeRate(base, quote, new BigDecimal(value))));
    }

    private void noRate(String base, String quote) {
        when(repo.findFirstByBaseCurrencyAndQuoteCurrencyOrderByEffectiveAtDescIdDesc(base, quote))
                .thenReturn(Optional.empty());
    }

    @Test
    void convertsAndRoundsToTheTargetCurrencyPrecision() {
        rate("SGD", "USD", "0.7377");

        var result = service.convert(new BigDecimal("33.33"), "SGD", "USD");

        assertThat(result.rate()).isEqualByComparingTo("0.7377");
        assertThat(result.amount()).isEqualByComparingTo("24.59"); // 24.587 -> 24.59
    }

    @Test
    void currenciesWithoutMinorUnitsRoundToWholeNumbers() {
        rate("SGD", "JPY", "110.5");

        // 10.01 * 110.5 = 1106.105 -> 1106 (JPY has no decimals)
        assertThat(service.convert(new BigDecimal("10.01"), "SGD", "JPY").amount()).isEqualByComparingTo("1106");
    }

    @Test
    void usesBankersRoundingAtTheMidpoint() {
        rate("SGD", "USD", "0.5");

        assertThat(service.convert(new BigDecimal("0.05"), "SGD", "USD").amount()).isEqualByComparingTo("0.02"); // 0.025 -> 0.02
        assertThat(service.convert(new BigDecimal("0.15"), "SGD", "USD").amount()).isEqualByComparingTo("0.08"); // 0.075 -> 0.08
    }

    @Test
    void fallsBackToTheInverseOfTheOppositePair() {
        noRate("SGD", "USD");
        rate("USD", "SGD", "1.35");

        var result = service.convert(new BigDecimal("100.00"), "SGD", "USD");

        assertThat(result.rate()).isEqualByComparingTo("0.7407407407");
        assertThat(result.amount()).isEqualByComparingTo("74.07");
    }

    @Test
    void directRateWinsOverTheInverse() {
        rate("SGD", "USD", "0.74");
        rate("USD", "SGD", "1.35");

        assertThat(service.rateFor("SGD", "USD")).isEqualByComparingTo("0.74");
    }

    @Test
    void missingRateIsAnError() {
        noRate("SGD", "JPY");
        noRate("JPY", "SGD");

        assertThatThrownBy(() -> service.convert(BigDecimal.TEN, "SGD", "JPY"))
                .isInstanceOf(ExchangeRateNotFoundException.class);
    }

    @Test
    void setRateValidatesItsInput() {
        assertThatThrownBy(() -> service.setRate("SGD", "SGD", BigDecimal.ONE)).isInstanceOf(InvalidTransferException.class);
        assertThatThrownBy(() -> service.setRate("SGD", "CHF", BigDecimal.ONE)).isInstanceOf(UnsupportedCurrencyException.class);
        assertThatThrownBy(() -> service.setRate("SGD", "USD", BigDecimal.ZERO)).isInstanceOf(InvalidTransferException.class);
        assertThatThrownBy(() -> service.setRate("SGD", "USD", new BigDecimal("-1"))).isInstanceOf(InvalidTransferException.class);
        verify(repo, never()).save(any());
    }

    @Test
    void setRateNormalisesCurrencyCodesAndStoresTheRate() {
        when(repo.save(any(ExchangeRate.class))).thenAnswer(i -> i.getArgument(0));

        ExchangeRate saved = service.setRate("sgd", "usd", new BigDecimal("0.74"));

        assertThat(saved.getBaseCurrency()).isEqualTo("SGD");
        assertThat(saved.getQuoteCurrency()).isEqualTo("USD");
        assertThat(saved.getRate()).isEqualByComparingTo("0.74");
        verify(repo).save(any(ExchangeRate.class));
        verify(repo, never()).findAllByOrderByEffectiveAtDescIdDesc();
        verifyNoMoreInteractions(repo);
    }
}
