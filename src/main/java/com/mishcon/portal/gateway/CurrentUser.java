package com.mishcon.portal.gateway;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.context.ReactiveSecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * Who is calling. With SSO on, the user comes from the token only. With SSO off (local
 * development) the caller's own X-User header is trusted.
 */
@Component
public class CurrentUser {
    private final boolean authEnabled;
    private final String claim;

    public CurrentUser(@Value("${portal.auth.enabled:false}") boolean authEnabled,
                       @Value("${portal.auth.user-claim:preferred_username}") String claim) {
        this.authEnabled = authEnabled;
        this.claim = claim;
    }

    public boolean authEnabled() {
        return authEnabled;
    }

    /** The user id, or an empty string when there is none. Never errors. */
    public Mono<String> of(ServerWebExchange exchange) {
        if (!authEnabled) {
            String header = exchange.getRequest().getHeaders().getFirst("X-User");
            return Mono.just(header == null ? "" : header.trim());
        }
        return ReactiveSecurityContextHolder.getContext()
                .map(ctx -> ctx.getAuthentication())
                .filter(a -> a instanceof JwtAuthenticationToken)
                .mapNotNull(a -> ((JwtAuthenticationToken) a).getToken().getClaimAsString(claim))
                .defaultIfEmpty("");
    }
}
