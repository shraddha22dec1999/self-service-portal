package com.mishcon.portal.gateway;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.NullNode;
import java.net.URI;
import java.util.function.Function;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.util.UriBuilder;
import reactor.core.publisher.Mono;

/**
 * Direct calls from the BFF to the portal services. Every call made for a user carries that
 * user's X-User, so the services and OPA still decide what the user may see.
 */
@Component
public class Downstream {
    final WebClient catalog;
    final WebClient requests;
    final WebClient provisioning;
    final WebClient audit;
    final WebClient notifications;

    Downstream(WebClient.Builder builder,
               @Value("${portal.services.catalog}") String catalogUrl,
               @Value("${portal.services.request}") String requestUrl,
               @Value("${portal.services.provisioning}") String provisioningUrl,
               @Value("${portal.services.audit}") String auditUrl,
               @Value("${portal.services.notification}") String notificationUrl,
               @Value("${portal.internal-token}") String internalToken) {
        this.catalog = client(builder, catalogUrl, internalToken);
        this.requests = client(builder, requestUrl, internalToken);
        this.provisioning = client(builder, provisioningUrl, internalToken);
        this.audit = client(builder, auditUrl, internalToken);
        this.notifications = client(builder, notificationUrl, internalToken);
    }

    private static WebClient client(WebClient.Builder builder, String url, String internalToken) {
        return builder.clone().baseUrl(url).defaultHeader("X-Internal-Token", internalToken).build();
    }

    /** GET. {@code user} may be null for calls that act for no user. */
    static Mono<JsonNode> get(WebClient client, Function<UriBuilder, URI> uri, String user) {
        return send(client, HttpMethod.GET, uri, user, null);
    }

    static Mono<JsonNode> send(WebClient client, HttpMethod method, Function<UriBuilder, URI> uri, String user,
                               Object body) {
        WebClient.RequestBodySpec spec = client.method(method).uri(uri).accept(MediaType.APPLICATION_JSON);
        if (user != null) {
            spec = spec.header("X-User", user);
        }
        WebClient.RequestHeadersSpec<?> ready = body == null ? spec : spec.bodyValue(body);
        return ready.exchangeToMono(response -> response.statusCode().isError()
                        ? response.bodyToMono(String.class).defaultIfEmpty("")
                                .flatMap(text -> Mono.<JsonNode>error(new DownstreamException(response.statusCode(), text)))
                        : response.bodyToMono(JsonNode.class))
                .defaultIfEmpty(NullNode.getInstance());
    }
}
