package com.finflow.exception;

import org.springframework.http.HttpStatus;

public class InvalidAccountStateException extends FinFlowException {

    public InvalidAccountStateException(String message) {
        super(message, HttpStatus.BAD_REQUEST, "INVALID_ACCOUNT_STATE");
    }
}
