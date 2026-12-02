package com.mishcon.portal.gateway;

import org.springframework.http.HttpStatusCode;

/** A portal service answered with an error. The BFF passes it back to the UI unchanged. */
public class DownstreamException extends RuntimeException {
    final HttpStatusCode status;
    final String body;

    DownstreamException(HttpStatusCode status, String body) {
        super("Downstream service answered " + status);
        this.status = status;
        this.body = body;
    }
}
