package com.mishcon.portal.gateway;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

/**
 * Publishes audit entries to Kafka (topic portal.audit, consumed by audit-service). The payload
 * matches AuditEvent in portal-common; the BFF is reactive, so it does not depend on that library.
 * Best effort: a broker failure is logged and never fails the user's call.
 */
@Component
class AuditEvents {
    static final String TOPIC = "portal.audit";
    private static final Logger log = LoggerFactory.getLogger(AuditEvents.class);

    private final KafkaTemplate<String, String> kafka;
    private final ObjectMapper json;
    private final String source;
    private final boolean enabled;

    AuditEvents(KafkaTemplate<String, String> kafka, ObjectMapper json,
                @Value("${spring.application.name:self-service-portal-bff}") String source,
                @Value("${portal.kafka.enabled:true}") boolean enabled) {
        this.kafka = kafka;
        this.json = json;
        this.source = source;
        this.enabled = enabled;
    }

    Mono<Void> publish(String actor, String action, String message) {
        if (!enabled) {
            return Mono.empty();
        }
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("eventId", UUID.randomUUID().toString());
        event.put("occurredAt", Instant.now());
        event.put("source", source);
        event.put("actor", actor);
        event.put("action", action);
        event.put("requestId", "");
        event.put("message", message);
        // send() can block while it looks up the broker, so keep it off the event loop.
        return Mono.fromCallable(() -> json.writeValueAsString(event))
                .flatMap(payload -> Mono.fromFuture(() -> kafka.send(TOPIC, payload)))
                .subscribeOn(Schedulers.boundedElastic())
                .then()
                .onErrorResume(e -> {
                    log.warn("Could not publish audit event {}: {}", action, e.getMessage());
                    return Mono.empty();
                });
    }
}
