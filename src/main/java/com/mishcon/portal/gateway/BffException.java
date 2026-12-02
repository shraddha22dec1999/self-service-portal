package com.mishcon.portal.gateway;

import org.springframework.http.HttpStatus;

/** An error the BFF itself raises. Turned into { "code": "...", "message": "..." } by {@link BffErrors}. */
public class BffException extends RuntimeException {
    final HttpStatus status;
    final String code;

    public BffException(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    static BffException noUser() {
        return new BffException(HttpStatus.UNAUTHORIZED, "NO_USER", "No signed-in user");
    }
}
