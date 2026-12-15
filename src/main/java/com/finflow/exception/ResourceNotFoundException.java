package com.finflow.exception;

import org.springframework.http.HttpStatus;

public class ResourceNotFoundException extends FinFlowException {

    public ResourceNotFoundException(String message) {
        super(message, HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND");
    }
}
