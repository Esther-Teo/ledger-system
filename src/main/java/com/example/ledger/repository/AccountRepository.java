package com.example.ledger.repository;

import com.example.ledger.model.Account;
import com.example.ledger.model.AccountType;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface AccountRepository extends JpaRepository<Account, Long> {

    /**
     * Locks the given rows (SELECT ... FOR UPDATE). Always ordered by id so every
     * posting acquires locks in the same order, which prevents deadlocks.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from Account a where a.id in :ids order by a.id")
    List<Account> findAllByIdForUpdate(@Param("ids") Collection<Long> ids);

    Optional<Account> findBySystemKey(String systemKey);

    /** Scalar lookups: they do not put the entity in the persistence context, so a later locking read is never stale. */
    @Query("select a.id from Account a where a.systemKey = :key")
    Optional<Long> findIdBySystemKey(@Param("key") String key);

    @Query("select a.currency from Account a where a.id = :id")
    Optional<String> findCurrencyById(@Param("id") Long id);

    List<Account> findByTypeOrderByIdAsc(AccountType type);
}
