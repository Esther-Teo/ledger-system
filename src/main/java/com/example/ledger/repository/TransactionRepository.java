package com.example.ledger.repository;

import com.example.ledger.model.LedgerTransaction;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TransactionRepository extends JpaRepository<LedgerTransaction, UUID> {

    Optional<LedgerTransaction> findByIdempotencyKey(String idempotencyKey);

    /** Row lock, so two concurrent reversals of the same transaction are serialised. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from LedgerTransaction t where t.id = :id")
    Optional<LedgerTransaction> findByIdForUpdate(@Param("id") UUID id);

    /** Transactions touching the account, ordered by timestamp. The entry id breaks ties deterministically. */
    @Query("select t from LedgerTransaction t, LedgerEntry e "
            + "where e.transactionId = t.id and e.accountId = :accountId "
            + "order by t.createdAt asc, e.id asc")
    List<LedgerTransaction> findHistoryByAccountId(@Param("accountId") Long accountId);
}
