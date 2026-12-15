package com.finflow.exception;

import org.springframework.http.HttpStatus;

public class InsufficientBalanceException extends FinFlowException {

    public InsufficientBalanceException(String message) {
        super(message, HttpStatus.UNPROCESSABLE_ENTITY, "INSUFFICIENT_BALANCE");
    }
}
