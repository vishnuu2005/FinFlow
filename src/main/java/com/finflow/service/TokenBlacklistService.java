package com.finflow.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.Date;

@Slf4j
@Service
public class TokenBlacklistService {

    private static final String BLACKLIST_PREFIX = "finflow:jwt:blacklist:";

    private final StringRedisTemplate stringRedisTemplate;
    private final boolean enabled;

    public TokenBlacklistService(
            StringRedisTemplate stringRedisTemplate,
            @Value("${finflow.cache.enabled:true}") boolean enabled
    ) {
        this.stringRedisTemplate = stringRedisTemplate;
        this.enabled = enabled;
    }

    public void blacklistToken(String tokenId, Date expiration) {
        if (!enabled || tokenId == null || expiration == null) {
            return;
        }
        long remainingMs = expiration.getTime() - Instant.now().toEpochMilli();
        if (remainingMs <= 0) {
            return;
        }
        try {
            stringRedisTemplate.opsForValue().set(
                    BLACKLIST_PREFIX + tokenId,
                    "revoked",
                    Duration.ofMillis(remainingMs)
            );
        } catch (Exception ex) {
            log.warn("Failed to blacklist tokenId={}: {}", tokenId, ex.getMessage());
        }
    }

    public boolean isBlacklisted(String tokenId) {
        if (!enabled || tokenId == null) {
            return false;
        }
        try {
            return Boolean.TRUE.equals(stringRedisTemplate.hasKey(BLACKLIST_PREFIX + tokenId));
        } catch (Exception ex) {
            log.warn("Failed to check token blacklist for tokenId={}: {}", tokenId, ex.getMessage());
            return false;
        }
    }
}
