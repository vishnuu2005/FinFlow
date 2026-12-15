package com.finflow.repository;

import com.finflow.entity.Transaction;
import com.finflow.enums.TransactionStatus;
import com.finflow.enums.TransactionType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface TransactionRepository extends JpaRepository<Transaction, Long> {

    Optional<Transaction> findByReferenceId(String referenceId);

    Optional<Transaction> findByIdempotencyKeyAndAccountId(String idempotencyKey, Long accountId);

    @Query("""
            SELECT t FROM Transaction t
            JOIN t.account a
            WHERE (:userId IS NULL OR a.user.id = :userId)
              AND (:accountId IS NULL OR a.id = :accountId)
              AND (:type IS NULL OR t.type = :type)
              AND (:status IS NULL OR t.status = :status)
            ORDER BY t.createdAt DESC, t.id DESC
            """)
    Page<Transaction> findHistory(
            @Param("userId") Long userId,
            @Param("accountId") Long accountId,
            @Param("type") TransactionType type,
            @Param("status") TransactionStatus status,
            Pageable pageable
    );
}
