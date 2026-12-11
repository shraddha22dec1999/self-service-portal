package com.mishcon.portal.gateway;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.NullNode;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientException;
import reactor.core.publisher.Mono;

/** Open Policy Agent, as the BFF uses it. Fails closed: if OPA cannot be reached the answer is 503. */
@Component
public class Opa {
    private final WebClient http;

    Opa(WebClient.Builder builder, @Value("${portal.opa.url}") String url,
        @Value("${OPA_AUTH_USERNAME:}") String username,
        @Value("${OPA_AUTH_PASSWORD:}") String password) {
        WebClient.Builder client = builder.clone().baseUrl(url);
        if (!username.isBlank() || !password.isBlank()) {
            if (username.isBlank() || password.isBlank()) {
                throw new IllegalStateException("OPA_AUTH_USERNAME and OPA_AUTH_PASSWORD must be set together");
            }
            client.defaultHeaders(headers -> headers.setBasicAuth(username, password));
        }
        this.http = client.build();
    }

    /** Role, team, effective approvers, menus, availability and billing access for a person. */
    public Mono<JsonNode> profile(String user) {
        return query("portal/profile/profile", Map.of("user", user));
    }

    public Mono<Boolean> allow(Map<String, Object> input) {
        return query("portal/approval/decision", input).map(r -> r.path("allow").asBoolean(false));
    }

    public Mono<Void> require(Map<String, Object> input, String message) {
        return allow(input).flatMap(ok -> ok ? Mono.<Void>empty()
                : Mono.error(new BffException(HttpStatus.FORBIDDEN, "OPA_DENIED", message)));
    }

    /** GET /v1/data/{path}. */
    public Mono<JsonNode> data(String path) {
        return http.get().uri("/v1/data/" + path).retrieve().bodyToMono(JsonNode.class)
                .map(body -> body.path("result"))
                .defaultIfEmpty(NullNode.getInstance())
                .onErrorMap(WebClientException.class, Opa::unavailable);
    }

    /** PUT /v1/data/{path}. */
    public Mono<Void> put(String path, Object value) {
        return http.put().uri("/v1/data/" + path).bodyValue(value).retrieve().toBodilessEntity().then()
                .onErrorMap(WebClientException.class, Opa::unavailable);
    }

    private Mono<JsonNode> query(String path, Map<String, Object> input) {
        return http.post().uri("/v1/data/" + path).bodyValue(Map.of("input", input))
                .retrieve().bodyToMono(JsonNode.class)
                .map(body -> body.path("result"))
                .defaultIfEmpty(NullNode.getInstance())
                .onErrorMap(WebClientException.class, Opa::unavailable);
    }

    private static BffException unavailable(Throwable e) {
        return new BffException(HttpStatus.SERVICE_UNAVAILABLE, "OPA_UNAVAILABLE", "Policy engine is not reachable");
    }
}
