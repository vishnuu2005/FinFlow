package com.finflow.service;

import com.finflow.exception.RateLimitExceededException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;

@Slf4j
@Service
public class RateLimitService {

    private static final String LOGIN_ATTEMPT_PREFIX = "finflow:rate:login:";

    private final StringRedisTemplate stringRedisTemplate;
    private final boolean enabled;
    private final int maxAttempts;
    private final Duration window;

    public RateLimitService(
            StringRedisTemplate stringRedisTemplate,
            @Value("${finflow.cache.enabled:true}") boolean enabled,
            @Value("${finflow.rate-limit.login-max-attempts:5}") int maxAttempts,
            @Value("${finflow.rate-limit.login-window-seconds:300}") long windowSeconds
    ) {
        this.stringRedisTemplate = stringRedisTemplate;
        this.enabled = enabled;
        this.maxAttempts = maxAttempts;
        this.window = Duration.ofSeconds(windowSeconds);
    }

    public void checkLoginRateLimit(String key) {
        if (!enabled || key == null) {
            return;
        }
        try {
            String value = stringRedisTemplate.opsForValue().get(LOGIN_ATTEMPT_PREFIX + key);
            if (value != null && Integer.parseInt(value) >= maxAttempts) {
                throw new RateLimitExceededException("Too many failed login attempts. Please try again later.");
            }
        } catch (RateLimitExceededException ex) {
            throw ex;
        } catch (Exception ex) {
            log.warn("Rate limit check skipped due to Redis error: {}", ex.getMessage());
        }
    }

    public void recordFailedLogin(String key) {
        if (!enabled || key == null) {
            return;
        }
        try {
            String redisKey = LOGIN_ATTEMPT_PREFIX + key;
            Long attempts = stringRedisTemplate.opsForValue().increment(redisKey);
            if (attempts != null && attempts == 1L) {
                stringRedisTemplate.expire(redisKey, window);
            }
        } catch (Exception ex) {
            log.warn("Rate limit increment skipped due to Redis error: {}", ex.getMessage());
        }
    }

    public void resetLoginAttempts(String key) {
        if (!enabled || key == null) {
            return;
        }
        try {
            stringRedisTemplate.delete(LOGIN_ATTEMPT_PREFIX + key);
        } catch (Exception ex) {
            log.warn("Rate limit reset skipped due to Redis error: {}", ex.getMessage());
        }
    }
}
