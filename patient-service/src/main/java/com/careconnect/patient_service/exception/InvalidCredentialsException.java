package com.careconnect.patient_service.exception;

/**
 * Thrown when login fails. The message is deliberately the same whether the email
 * doesn't exist or the password is wrong, so attackers can't find out which emails have accounts.
 * GlobalExceptionHandler turns this into an HTTP 401.
 */
public class InvalidCredentialsException extends RuntimeException {

    public InvalidCredentialsException() {
        super("Invalid email or password");
    }
}
