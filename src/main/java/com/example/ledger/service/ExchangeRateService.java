package com.example.ledger.service;

import com.example.ledger.config.LedgerProperties;
import com.example.ledger.exception.ExchangeRateNotFoundException;
import com.example.ledger.exception.InvalidTransferException;
import com.example.ledger.exception.UnsupportedCurrencyException;
import com.example.ledger.model.ExchangeRate;
import com.example.ledger.repository.ExchangeRateRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Optional;

@Service
public class ExchangeRateService {

    /** The rate used and the converted amount, already rounded to the target currency's precision. */
    public record Conversion(BigDecimal rate, BigDecimal amount) {}

    private static final int RATE_SCALE = 10;

    private final ExchangeRateRepository rates;
    private final LedgerProperties props;

    public ExchangeRateService(ExchangeRateRepository rates, LedgerProperties props) {
        this.rates = rates;
        this.props = props;
    }

    /** Appends a new rate. History is kept; the latest rate for a pair wins. */
    @Transactional
    public ExchangeRate setRate(String base, String quote, BigDecimal rate) {
        String b = base.toUpperCase();
        String q = quote.toUpperCase();
        if (b.equals(q)) throw new InvalidTransferException("Base and quote currencies must differ");
        if (!props.supports(b)) throw new UnsupportedCurrencyException(b);
        if (!props.supports(q)) throw new UnsupportedCurrencyException(q);
        BigDecimal scaled = rate.setScale(RATE_SCALE, RoundingMode.HALF_EVEN);
        if (scaled.signum() <= 0) throw new InvalidTransferException("Rate must be greater than zero");
        return rates.save(new ExchangeRate(b, q, scaled));
    }

    /** Direct rate if one exists, otherwise the inverse of the opposite pair. */
    @Transactional(readOnly = true)
    public BigDecimal rateFor(String from, String to) {
        Optional<ExchangeRate> direct =
                rates.findFirstByBaseCurrencyAndQuoteCurrencyOrderByEffectiveAtDescIdDesc(from, to);
        if (direct.isPresent()) return direct.get().getRate();

        Optional<ExchangeRate> inverse =
                rates.findFirstByBaseCurrencyAndQuoteCurrencyOrderByEffectiveAtDescIdDesc(to, from);
        if (inverse.isPresent()) {
            return BigDecimal.ONE.divide(inverse.get().getRate(), RATE_SCALE, RoundingMode.HALF_EVEN);
        }
        throw new ExchangeRateNotFoundException(from, to);
    }

    @Transactional(readOnly = true)
    public Conversion convert(BigDecimal amount, String from, String to) {
        BigDecimal rate = rateFor(from, to);
        return new Conversion(rate, Money.round(amount.multiply(rate), to));
    }

    @Transactional(readOnly = true)
    public List<ExchangeRate> list() {
        return rates.findAllByOrderByEffectiveAtDescIdDesc();
    }
}
