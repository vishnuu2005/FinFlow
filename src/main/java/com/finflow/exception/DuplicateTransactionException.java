package com.finflow.exception;

import org.springframework.http.HttpStatus;

public class DuplicateTransactionException extends FinFlowException {

    public DuplicateTransactionException(String message) {
        super(message, HttpStatus.CONFLICT, "DUPLICATE_TRANSACTION");
    }
}
