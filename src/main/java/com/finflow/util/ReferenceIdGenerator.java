package com.finflow.util;

import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.UUID;

@Component
public class ReferenceIdGenerator {

    private static final DateTimeFormatter COMPACT_DATE =
            DateTimeFormatter.ofPattern("yyyyMMdd").withZone(ZoneOffset.UTC);

    public String generateTransactionReference() {
        return generate("TXN");
    }

    public String generateTransferReference() {
        return generate("TRF");
    }

    private String generate(String prefix) {
        String datePart = COMPACT_DATE.format(Instant.now());
        String randomPart = UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
        return prefix + "-" + datePart + "-" + randomPart;
    }
}
