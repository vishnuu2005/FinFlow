package com.finflow.exception;

import org.springframework.http.HttpStatus;

public class BadRequestException extends FinFlowException {

    public BadRequestException(String message) {
        super(message, HttpStatus.BAD_REQUEST, "BAD_REQUEST");
    }
}
