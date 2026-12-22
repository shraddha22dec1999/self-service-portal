package com.mishcon.portal.gateway;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Map;
import java.util.function.Consumer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.http.server.reactive.ServerHttpRequestDecorator;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * Runs on every proxied call.
 * 1. Service-to-service calls: anything under /internal is forwarded only when the caller sends the
 *    shared X-Internal-Token. Without it the answer is 404, so browsers cannot reach those endpoints.
 * 2. UI calls: tell the services who is calling. With SSO on, X-User comes from the token and any
 *    X-User sent by the browser is thrown away. With SSO off the caller's own X-User is used.
 * 3. The raw audit, analytics, directory-management and revocation routes are restricted to super admins.
 *    Everyone else reads their own audit slice through /api/v1/bff/audit.
 */
@Component
public class AccessFilter implements GlobalFilter, Ordered {
    static final String INTERNAL_TOKEN_HEADER = "X-Internal-Token";

    private final byte[] internalToken;
    private final CurrentUser currentUser;
    private final Opa opa;

    public AccessFilter(@Value("${portal.internal-token:}") String internalToken, CurrentUser currentUser, Opa opa) {
        this.internalToken = internalToken.getBytes(StandardCharsets.UTF_8);
        this.currentUser = currentUser;
        this.opa = opa;
    }

    /**
     * Revocations are admin only here because the raw route has no rule of its own. Everyone else
     * revokes through POST /api/v1/bff/requests/{id}/revoke, where OPA's "revoke" rule decides.
     */
    static boolean isAdminOnly(String path) {
        return path.startsWith("/api/v1/audit") || path.startsWith("/api/v1/analytics")
                || path.startsWith("/api/v1/provisioning/directory")
                || path.startsWith("/api/v1/provisioning/revocations")
                || path.startsWith("/api/v1/provisioning/journeys");
    }

    static boolean isInternal(String path) {
        return path.contains("/internal");
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        ServerHttpRequest request = exchange.getRequest();
        if (isInternal(request.getURI().getPath())) {
            if (!validToken(request.getHeaders().getFirst(INTERNAL_TOKEN_HEADER))) {
                return reject(exchange, HttpStatus.NOT_FOUND);
            }
            // A service call acts for no user. Do not pass on the shared secret either.
            return chain.filter(withHeaders(exchange, h -> {
                h.remove("X-User");
                h.remove(INTERNAL_TOKEN_HEADER);
            }));
        }
        boolean adminOnly = isAdminOnly(request.getURI().getPath());
        if (!currentUser.authEnabled() && !adminOnly) {
            return chain.filter(exchange);
        }
        return currentUser.of(exchange).flatMap(user -> {
            if (user.isBlank()) {
                return reject(exchange, HttpStatus.UNAUTHORIZED);
            }
            Mono<Boolean> allowed = adminOnly ? opa.allow(Map.of("action", "admin", "user", user)) : Mono.just(true);
            return allowed.flatMap(ok -> !ok ? reject(exchange, HttpStatus.FORBIDDEN)
                    : currentUser.authEnabled() ? chain.filter(withHeaders(exchange, h -> h.set("X-User", user)))
                    : chain.filter(exchange));
        });
    }

    /**
     * The request headers are read-only once Spring Security has wrapped the request, so
     * {@code request.mutate().headers(...)} cannot be used. Forward a copy instead.
     */
    private static ServerWebExchange withHeaders(ServerWebExchange exchange, Consumer<HttpHeaders> change) {
        HttpHeaders headers = new HttpHeaders();
        headers.putAll(exchange.getRequest().getHeaders());
        change.accept(headers);
        ServerHttpRequest forwarded = new ServerHttpRequestDecorator(exchange.getRequest()) {
            @Override
            public HttpHeaders getHeaders() {
                return headers;
            }
        };
        return exchange.mutate().request(forwarded).build();
    }

    private boolean validToken(String presented) {
        return internalToken.length > 0 && presented != null
                && MessageDigest.isEqual(internalToken, presented.getBytes(StandardCharsets.UTF_8));
    }

    private static Mono<Void> reject(ServerWebExchange exchange, HttpStatus status) {
        exchange.getResponse().setStatusCode(status);
        return exchange.getResponse().setComplete();
    }

    @Override
    public int getOrder() {
        return -1;
    }
}
