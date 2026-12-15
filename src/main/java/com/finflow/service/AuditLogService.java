package com.finflow.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;

@Service
public class AuditLogService {

    private static final Logger AUDIT_LOG = LoggerFactory.getLogger("com.finflow.audit");

    public void logFinancialEvent(
            String action,
            String actorUsername,
            String referenceId,
            String accountNumber,
            BigDecimal amount,
            String outcome
    ) {
        AUDIT_LOG.info(
                "AUDIT action={} actor={} ref={} account={} amount={} outcome={}",
                action, actorUsername, referenceId, accountNumber, amount, outcome
        );
    }

    public void logTransferEvent(
            String actorUsername,
            String transferReference,
            String fromAccount,
            String toAccount,
            BigDecimal amount,
            String outcome
    ) {
        AUDIT_LOG.info(
                "AUDIT action=TRANSFER actor={} ref={} from={} to={} amount={} outcome={}",
                actorUsername, transferReference, fromAccount, toAccount, amount, outcome
        );
    }

    public void logSecurityEvent(String action, String actorUsername, String details) {
        AUDIT_LOG.info("AUDIT action={} actor={} details={}", action, actorUsername, details);
    }
}
