package com.mishcon.portal.gateway;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.KafkaTemplate;

class AuditEventsTest {
    @Test
    void doesNotContactKafkaWhenEventsAreDisabled() {
        KafkaTemplate<String, String> kafka = mock(KafkaTemplate.class);
        AuditEvents events = new AuditEvents(kafka, new ObjectMapper(), "demo-bff", false);

        events.publish("shraddha", "approver.away", "test").block();

        verifyNoInteractions(kafka);
    }
}
