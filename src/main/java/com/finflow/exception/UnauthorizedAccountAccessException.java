package com.finflow.exception;

import org.springframework.http.HttpStatus;

public class UnauthorizedAccountAccessException extends FinFlowException {

    public UnauthorizedAccountAccessException(String message) {
        super(message, HttpStatus.FORBIDDEN, "UNAUTHORIZED_ACCOUNT_ACCESS");
    }
}
