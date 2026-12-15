package com.finflow.exception;

import org.springframework.http.HttpStatus;

public class TokenRefreshException extends FinFlowException {

    public TokenRefreshException(String message) {
        super(message, HttpStatus.UNAUTHORIZED, "INVALID_REFRESH_TOKEN");
    }
}
