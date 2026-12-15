package com.finflow.service;

import com.finflow.dto.response.AccountResponse;
import com.finflow.dto.response.BalanceResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.Optional;

@Slf4j
@Service
public class AccountCacheService {

    private static final String ACCOUNT_KEY_PREFIX = "finflow:account:";
    private static final String BALANCE_KEY_PREFIX = "finflow:balance:";

    private final RedisTemplate<String, Object> redisTemplate;
    private final boolean cacheEnabled;
    private final Duration accountTtl;
    private final Duration balanceTtl;

    public AccountCacheService(
            RedisTemplate<String, Object> redisTemplate,
            @Value("${finflow.cache.enabled:true}") boolean cacheEnabled,
            @Value("${finflow.cache.account-ttl-seconds:300}") long accountTtlSeconds,
            @Value("${finflow.cache.balance-ttl-seconds:120}") long balanceTtlSeconds
    ) {
        this.redisTemplate = redisTemplate;
        this.cacheEnabled = cacheEnabled;
        this.accountTtl = Duration.ofSeconds(accountTtlSeconds);
        this.balanceTtl = Duration.ofSeconds(balanceTtlSeconds);
    }

    public Optional<AccountResponse> getAccount(Long accountId) {
        if (!cacheEnabled || accountId == null) {
            return Optional.empty();
        }
        try {
            Object cached = redisTemplate.opsForValue().get(ACCOUNT_KEY_PREFIX + accountId);
            if (cached instanceof AccountResponse response) {
                return Optional.of(response);
            }
        } catch (Exception ex) {
            log.warn("Redis getAccount failed for accountId={}: {}", accountId, ex.getMessage());
        }
        return Optional.empty();
    }

    public void putAccount(AccountResponse account) {
        if (!cacheEnabled || account == null || account.getId() == null) {
            return;
        }
        try {
            redisTemplate.opsForValue().set(ACCOUNT_KEY_PREFIX + account.getId(), account, accountTtl);
        } catch (Exception ex) {
            log.warn("Redis putAccount failed for accountId={}: {}", account.getId(), ex.getMessage());
        }
    }

    public Optional<BalanceResponse> getBalance(Long accountId) {
        if (!cacheEnabled || accountId == null) {
            return Optional.empty();
        }
        try {
            Object cached = redisTemplate.opsForValue().get(BALANCE_KEY_PREFIX + accountId);
            if (cached instanceof BalanceResponse response) {
                return Optional.of(response);
            }
        } catch (Exception ex) {
            log.warn("Redis getBalance failed for accountId={}: {}", accountId, ex.getMessage());
        }
        return Optional.empty();
    }

    public void putBalance(BalanceResponse balance) {
        if (!cacheEnabled || balance == null || balance.getAccountId() == null) {
            return;
        }
        try {
            redisTemplate.opsForValue().set(BALANCE_KEY_PREFIX + balance.getAccountId(), balance, balanceTtl);
        } catch (Exception ex) {
            log.warn("Redis putBalance failed for accountId={}: {}", balance.getAccountId(), ex.getMessage());
        }
    }

    public void evictAccountAndBalance(Long accountId) {
        if (!cacheEnabled || accountId == null) {
            return;
        }
        try {
            redisTemplate.delete(ACCOUNT_KEY_PREFIX + accountId);
            redisTemplate.delete(BALANCE_KEY_PREFIX + accountId);
        } catch (Exception ex) {
            log.warn("Redis eviction failed for accountId={}: {}", accountId, ex.getMessage());
        }
    }
}
