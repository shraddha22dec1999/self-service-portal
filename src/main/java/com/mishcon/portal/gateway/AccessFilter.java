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
    private final boolean basicAuthEnabled;

    public AccessFilter(@Value("${portal.internal-token:}") String internalToken, CurrentUser currentUser, Opa opa,
                       @Value("${portal.access.basic.enabled:false}") boolean basicAuthEnabled) {
        this.internalToken = internalToken.getBytes(StandardCharsets.UTF_8);
        this.currentUser = currentUser;
        this.opa = opa;
        this.basicAuthEnabled = basicAuthEnabled;
    }

    static boolean isAdminOnly(String path) {
        return path.startsWith("/api/v1/audit") || path.startsWith("/api/v1/analytics")
                || path.startsWith("/api/v1/provisioning/directory")
                || path.startsWith("/api/v1/provisioning/revocations");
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
            // Drop caller-supplied headers; Gateway adds the server-side service token to the route.
            return chain.filter(withHeaders(exchange, h -> {
                h.remove("X-User");
                h.remove(INTERNAL_TOKEN_HEADER);
                h.remove(HttpHeaders.AUTHORIZATION);
            }));
        }
        boolean adminOnly = isAdminOnly(request.getURI().getPath());
        ServerWebExchange userExchange = withHeaders(exchange, h -> {
            h.remove(INTERNAL_TOKEN_HEADER);
            if (basicAuthEnabled) {
                h.remove(HttpHeaders.AUTHORIZATION);
            }
        });
        if (!currentUser.authEnabled() && !adminOnly) {
            return chain.filter(userExchange);
        }
        return currentUser.of(userExchange).flatMap(user -> {
            if (user.isBlank()) {
                return reject(userExchange, HttpStatus.UNAUTHORIZED);
            }
            Mono<Boolean> allowed = adminOnly ? opa.allow(Map.of("action", "admin", "user", user)) : Mono.just(true);
            return allowed.flatMap(ok -> !ok ? reject(userExchange, HttpStatus.FORBIDDEN)
                    : currentUser.authEnabled() ? chain.filter(withHeaders(userExchange, h -> h.set("X-User", user)))
                    : chain.filter(userExchange));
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
