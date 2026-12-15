package com.finflow.exception;

import org.springframework.http.HttpStatus;

public class RateLimitExceededException extends FinFlowException {

    public RateLimitExceededException(String message) {
        super(message, HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMIT_EXCEEDED");
    }
}
