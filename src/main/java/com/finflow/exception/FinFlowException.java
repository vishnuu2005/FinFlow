package com.finflow.exception;

import lombok.Getter;
import org.springframework.http.HttpStatus;

@Getter
public abstract class FinFlowException extends RuntimeException {

    private final HttpStatus status;
    private final String errorCode;

    protected FinFlowException(String message, HttpStatus status, String errorCode) {
        super(message);
        this.status = status;
        this.errorCode = errorCode;
    }
}
