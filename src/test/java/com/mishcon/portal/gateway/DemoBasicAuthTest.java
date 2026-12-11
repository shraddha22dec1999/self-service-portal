package com.mishcon.portal.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.reactive.AutoConfigureWebTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.reactive.server.WebTestClient;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "portal.auth.enabled=false",
        "portal.access.basic.enabled=true",
        "PORTAL_ACCESS_USERNAME=portal-demo",
        "PORTAL_ACCESS_PASSWORD=test-secret"
})
@AutoConfigureWebTestClient
class DemoBasicAuthTest {
    @Autowired
    WebTestClient web;

    @Test
    void requiresBasicAuthForPublicRoutes() {
        web.get().uri("/unknown").exchange()
                .expectStatus().isUnauthorized()
                .expectHeader().value("WWW-Authenticate", value -> assertThat(value).contains("Basic"));
        web.get().uri("/unknown").headers(headers -> headers.setBasicAuth("portal-demo", "test-secret"))
                .exchange().expectStatus().isNotFound();
    }

    @Test
    void keepsHealthChecksPublic() {
        web.get().uri("/actuator/health").exchange().expectStatus().isOk();
    }
}
