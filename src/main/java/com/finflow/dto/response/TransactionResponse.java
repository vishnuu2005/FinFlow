package com.finflow.dto.response;

import com.finflow.enums.TransactionStatus;
import com.finflow.enums.TransactionType;
import lombok.Builder;
import lombok.Getter;

import java.math.BigDecimal;
import java.time.Instant;

@Getter
@Builder
public class TransactionResponse {
    private final Long id;
    private final String referenceId;
    private final Long accountId;
    private final String accountNumber;
    private final TransactionType type;
    private final BigDecimal amount;
    private final BigDecimal balanceAfter;
    private final TransactionStatus status;
    private final String description;
    private final String transferReference;
    private final Instant createdAt;
}
