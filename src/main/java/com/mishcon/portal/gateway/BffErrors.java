package com.mishcon.portal.gateway;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.reactive.function.client.WebClientRequestException;

/** One error shape for every BFF endpoint, the same as the services use. */
@RestControllerAdvice
class BffErrors {
    record ApiError(String code, String message) {}

    /** Pass the service's own error (for example an OPA refusal) back to the UI unchanged. */
    @ExceptionHandler(DownstreamException.class)
    ResponseEntity<Object> downstream(DownstreamException e) {
        Object body = e.body.isBlank()
                ? new ApiError("UPSTREAM_ERROR", "A portal service answered " + e.status.value())
                : e.body;
        return ResponseEntity.status(e.status).contentType(MediaType.APPLICATION_JSON).body(body);
    }

    @ExceptionHandler(WebClientRequestException.class)
    ResponseEntity<ApiError> unreachable(WebClientRequestException e) {
        return ResponseEntity.status(HttpStatus.BAD_GATEWAY)
                .body(new ApiError("SERVICE_UNAVAILABLE", "A portal service is not reachable"));
    }

    @ExceptionHandler(BffException.class)
    ResponseEntity<ApiError> bff(BffException e) {
        return ResponseEntity.status(e.status).body(new ApiError(e.code, e.getMessage()));
    }
}
