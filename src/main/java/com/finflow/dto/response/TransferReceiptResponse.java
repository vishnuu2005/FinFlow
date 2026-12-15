package com.finflow.dto.response;

import com.finflow.enums.TransferStatus;
import lombok.Builder;
import lombok.Getter;

import java.math.BigDecimal;
import java.time.Instant;

@Getter
@Builder
public class TransferReceiptResponse {
    private final String transferReference;
    private final String idempotencyKey;
    private final String fromAccountNumber;
    private final String toAccountNumber;
    private final BigDecimal amount;
    private final String currency;
    private final BigDecimal senderBalanceAfter;
    private final TransferStatus status;
    private final String description;
    private final boolean idempotentReplay;
    private final Instant timestamp;
}
