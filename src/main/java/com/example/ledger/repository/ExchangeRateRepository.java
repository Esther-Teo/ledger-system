package com.example.ledger.repository;

import com.example.ledger.model.ExchangeRate;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ExchangeRateRepository extends JpaRepository<ExchangeRate, Long> {

    Optional<ExchangeRate> findFirstByBaseCurrencyAndQuoteCurrencyOrderByEffectiveAtDescIdDesc(String base, String quote);

    List<ExchangeRate> findAllByOrderByEffectiveAtDescIdDesc();
}
