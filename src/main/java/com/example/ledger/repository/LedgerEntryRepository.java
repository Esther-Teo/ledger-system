package com.example.ledger.repository;

import com.example.ledger.model.LedgerEntry;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface LedgerEntryRepository extends JpaRepository<LedgerEntry, Long> {

    List<LedgerEntry> findByTransactionId(UUID transactionId);

    /** Entry ids grow in insertion order, and entries of one account are inserted under that account's row lock. */
    List<LedgerEntry> findByAccountIdOrderByIdAsc(Long accountId);
}
