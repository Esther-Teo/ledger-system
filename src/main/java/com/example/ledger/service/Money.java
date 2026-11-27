package com.example.ledger.service;

import com.example.ledger.exception.InvalidTransferException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Currency;

/** Currency-aware precision helpers. SGD/USD have 2 decimals, JPY has 0. */
public final class Money {

    private Money() {}

    public static int fractionDigits(String currency) {
        return Math.max(Currency.getInstance(currency).getDefaultFractionDigits(), 0);
    }

    /** Rejects amounts with more decimals than the currency has (e.g. 0.5 JPY). */
    public static void requireValidScale(BigDecimal amount, String currency) {
        if (amount.stripTrailingZeros().scale() > fractionDigits(currency)) {
            throw new InvalidTransferException("Amount " + amount.toPlainString() + " has too many decimal places for "
                    + currency + " (max " + fractionDigits(currency) + ")");
        }
    }

    /** Banker's rounding: unbiased across many conversions. */
    public static BigDecimal round(BigDecimal amount, String currency) {
        return amount.setScale(fractionDigits(currency), RoundingMode.HALF_EVEN);
    }
}
