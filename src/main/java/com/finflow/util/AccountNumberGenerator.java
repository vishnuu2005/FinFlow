package com.finflow.util;

import org.springframework.stereotype.Component;

import java.security.SecureRandom;

@Component
public class AccountNumberGenerator {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String PREFIX = "40";

    /**
     * Generates a 14-digit unique-candidate bank account number starting with "40".
     */
    public String generate() {
        StringBuilder sb = new StringBuilder(14);
        sb.append(PREFIX);
        for (int i = 0; i < 12; i++) {
            sb.append(RANDOM.nextInt(10));
        }
        return sb.toString();
    }
}
