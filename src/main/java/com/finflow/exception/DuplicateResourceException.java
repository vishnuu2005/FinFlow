package com.finflow.exception;

import org.springframework.http.HttpStatus;

public class DuplicateResourceException extends FinFlowException {

    public DuplicateResourceException(String message) {
        super(message, HttpStatus.CONFLICT, "DUPLICATE_RESOURCE");
    }
}
