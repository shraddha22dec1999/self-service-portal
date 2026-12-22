package com.mishcon.portal.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.reactive.AutoConfigureWebTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;

/**
 * Every portal service is played by one stub HTTP server. It records the headers of the last
 * call to each path and answers with canned JSON.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "portal.internal-token=test-token")
@AutoConfigureWebTestClient
class AccessTest {
    static final Map<String, Map<String, String>> seen = new ConcurrentHashMap<>();
    static final HttpServer stub = start();

    static HttpServer start() {
        try {
            HttpServer s = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            s.createContext("/", exchange -> {
                String path = exchange.getRequestURI().getPath();
                Map<String, String> headers = new ConcurrentHashMap<>();
                exchange.getRequestHeaders().forEach((k, v) -> headers.put(k.toLowerCase(), String.join(",", v)));
                seen.put(path, headers);
                String query = exchange.getRequestURI().getQuery() == null ? "" : exchange.getRequestURI().getQuery();
                String input = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                String body;
                int status = 200;
                if (path.equals("/v1/data/portal/profile/profile")) {
                    body = "{\"result\":{\"role\":\"employee\",\"menus\":[\"catalog\"]}}";
                } else if (path.equals("/v1/data/portal/approval/decision")) {
                    body = "{\"result\":{\"allow\":" + input.contains("super_admin") + "}}";
                } else if (path.equals("/api/v1/audit")) {
                    body = "[{\"seq\":1,\"actor\":\"shraddha\",\"requestId\":\"REQ-1\"},"
                            + "{\"seq\":2,\"actor\":\"x\",\"requestId\":\"REQ-2\"},"
                            + "{\"seq\":3,\"actor\":\"y\",\"requestId\":\"REQ-1\"}]";
                } else if (path.equals("/api/v1/audit/verify")) {
                    body = "{\"intact\":true}";
                } else if (path.equals("/api/v1/requests") && query.contains("scope=involved")) {
                    body = "[{\"id\":\"REQ-1\"}]";
                } else if (path.equals("/api/v1/requests/REQ-9")) {
                    status = 403;
                    body = "{\"code\":\"OPA_DENIED\",\"message\":\"not yours\"}";
                } else if (path.equals("/api/v1/provisioning/journeys/REQ-7/kts")) {
                    body = "[{\"name\":\"Secure coding\",\"attendee\":\"ishaan\",\"trainer\":\"amit\",\"status\":\"SCHEDULED\"}]";
                } else if (path.equals("/api/v1/requests/REQ-7/journey")) {
                    body = "{\"raised\":[],\"closed\":[{\"id\":\"REQ-3\"}]}";
                } else if (path.startsWith("/api/v1/provisioning/journeys/")) {
                    body = "{\"status\":\"COMPLETED\"}";
                } else if (path.equals("/api/v1/requests/REQ-7")) {
                    body = "{\"id\":\"REQ-7\",\"status\":\"ACTIVE\",\"requester\":\"aman\","
                            + "\"catalogueId\":\"people_lifecycle_catalogue\",\"capability\":\"Leaver journey\"}";
                } else if (path.startsWith("/api/v1/requests/")) {
                    body = "{\"id\":\"REQ-1\",\"status\":\"ACTIVE\"}";
                } else {
                    body = "[]";
                }
                byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(status, bytes.length);
                exchange.getResponseBody().write(bytes);
                exchange.close();
            });
            s.start();
            return s;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @DynamicPropertySource
    static void services(DynamicPropertyRegistry r) {
        String url = "http://127.0.0.1:" + stub.getAddress().getPort();
        for (String name : new String[] {"catalog", "request", "provisioning", "audit", "notification"}) {
            r.add("portal.services." + name, () -> url);
        }
        r.add("portal.opa.url", () -> url);
    }

    @AfterAll
    static void stop() {
        stub.stop(0);
    }

    @Autowired
    WebTestClient web;

    @BeforeEach
    void clear() {
        seen.clear();
    }

    @Test
    void internalPathsAreHiddenWithoutTheToken() {
        web.get().uri("/internal/audit?requestId=REQ-1").exchange().expectStatus().isNotFound();
        web.post().uri("/internal/notifications").exchange().expectStatus().isNotFound();
        web.get().uri("/api/v1/catalogues/internal/iam").exchange().expectStatus().isNotFound();
        web.get().uri("/internal/audit?requestId=REQ-1").header("X-Internal-Token", "wrong")
                .exchange().expectStatus().isNotFound();
        assertThat(seen).isEmpty();
    }

    @Test
    void internalCallsAreForwardedWithoutTheSecretOrAUser() {
        web.get().uri("/api/v1/catalogues/internal/iam")
                .header("X-Internal-Token", "test-token").header("X-User", "someone")
                .exchange().expectStatus().isOk();
        Map<String, String> headers = seen.get("/api/v1/catalogues/internal/iam");
        assertThat(headers).doesNotContainKeys("x-internal-token", "x-user");
    }

    @Test
    void uiCallsAreForwardedWithTheUser() {
        web.get().uri("/api/v1/notifications").header("X-User", "shraddha").exchange().expectStatus().isOk();
        assertThat(seen.get("/api/v1/notifications")).containsEntry("x-user", "shraddha");
    }

    @Test
    void meReturnsTheUserAndTheirOpaProfile() {
        web.get().uri("/api/v1/me").header("X-User", "shraddha").exchange()
                .expectStatus().isOk().expectBody()
                .jsonPath("$.id").isEqualTo("shraddha")
                .jsonPath("$.role").isEqualTo("employee")
                .jsonPath("$.menus[0]").isEqualTo("catalog");
    }

    @Test
    void rawAuditRoutesAreForSuperAdminsOnly() {
        web.get().uri("/api/v1/audit").header("X-User", "shraddha").exchange().expectStatus().isForbidden();
        web.get().uri("/api/v1/analytics/summary").exchange().expectStatus().isUnauthorized();
        web.get().uri("/api/v1/audit").header("X-User", "super_admin_1").exchange().expectStatus().isOk();
    }

    @Test
    void directoryManagementRoutesAreForSuperAdminsOnly() {
        web.get().uri("/api/v1/provisioning/directory/groups").header("X-User", "shraddha")
                .exchange().expectStatus().isForbidden();
        web.get().uri("/api/v1/provisioning/directory/groups").header("X-User", "super_admin_1")
                .exchange().expectStatus().isOk();
    }

    @Test
    void rawRevocationRouteIsForSuperAdminsOnly() {
        web.post().uri("/api/v1/provisioning/revocations").header("X-User", "deepesh")
                .exchange().expectStatus().isForbidden();
        assertThat(seen).doesNotContainKey("/api/v1/provisioning/revocations");
        web.post().uri("/api/v1/provisioning/revocations").header("X-User", "super_admin_1")
                .exchange().expectStatus().isOk();
    }

    @Test
    void rawJourneyKtRoutesAreForSuperAdminsOnly() {
        web.put().uri("/api/v1/provisioning/journeys/REQ-7/kts/Induction").header("X-User", "deepesh")
                .exchange().expectStatus().isForbidden();
        assertThat(seen).doesNotContainKey("/api/v1/provisioning/journeys/REQ-7/kts/Induction");
    }

    @Test
    void aKtNeedsOpasPermissionToBeMarked() {
        web.post().uri("/api/v1/bff/requests/REQ-7/kts").header("X-User", "deepesh")
                .bodyValue(Map.of("kt", "Secure coding", "completed", true, "evidence", "Session"))
                .exchange().expectStatus().isForbidden().expectBody().jsonPath("$.code").isEqualTo("OPA_DENIED");
        assertThat(seen).doesNotContainKey("/api/v1/provisioning/journeys/REQ-7/kts/Secure coding");
        web.post().uri("/api/v1/bff/requests/REQ-7/kts").header("X-User", "super_admin_1")
                .bodyValue(Map.of("kt", "Secure coding", "completed", true, "evidence", "Session"))
                .exchange().expectStatus().isOk();
        assertThat(seen).containsKey("/api/v1/provisioning/journeys/REQ-7/kts/Secure coding");
    }

    @Test
    void aLeaverJourneyShowsWhatItDid() {
        web.get().uri("/api/v1/bff/requests/REQ-7").header("X-User", "super_admin_1").exchange()
                .expectStatus().isOk().expectBody()
                .jsonPath("$.journey.closed[0].id").isEqualTo("REQ-3")
                .jsonPath("$.journey.kts[0].name").isEqualTo("Secure coding")
                .jsonPath("$.journey.kts[0].canComplete").isEqualTo(true);
    }

    @Test
    void meSaysWhetherThePersonHasLeft() {
        web.get().uri("/api/v1/me").header("X-User", "shraddha").exchange()
                .expectStatus().isOk().expectBody().jsonPath("$.employment").isEqualTo("active");
    }

    @Test
    void requestDetailsSayWhetherTheUserMayRevokeALeaver() {
        web.get().uri("/api/v1/bff/requests/REQ-7").header("X-User", "super_admin_1").exchange()
                .expectStatus().isOk().expectBody().jsonPath("$.canRevoke").isEqualTo(true);
        web.get().uri("/api/v1/bff/requests/REQ-7").header("X-User", "deepesh").exchange()
                .expectStatus().isOk().expectBody().jsonPath("$.canRevoke").isEqualTo(false);
    }

    @Test
    void onlyLeaverRequestsCanBeRevoked() {
        web.get().uri("/api/v1/bff/requests/REQ-1").header("X-User", "super_admin_1").exchange()
                .expectStatus().isOk().expectBody().jsonPath("$.canRevoke").isEqualTo(false);
    }

    @Test
    void auditIsScopedToTheUsersOwnRequests() {
        web.get().uri("/api/v1/bff/audit").header("X-User", "shraddha").exchange()
                .expectStatus().isOk().expectBody()
                .jsonPath("$.scope").isEqualTo("mine")
                .jsonPath("$.entries.length()").isEqualTo(2)
                .jsonPath("$.verification.intact").isEqualTo(true);
        web.get().uri("/api/v1/bff/audit").header("X-User", "super_admin_1").exchange()
                .expectStatus().isOk().expectBody()
                .jsonPath("$.scope").isEqualTo("all")
                .jsonPath("$.entries.length()").isEqualTo(3);
    }

    @Test
    void dashboardCombinesFourCalls() {
        web.get().uri("/api/v1/bff/dashboard").header("X-User", "shraddha").exchange()
                .expectStatus().isOk().expectBody()
                .jsonPath("$.catalogues").isArray()
                .jsonPath("$.mine").isArray()
                .jsonPath("$.approvals").isArray()
                .jsonPath("$.notifications").isArray();
        assertThat(seen).containsKeys("/api/v1/catalogues", "/api/v1/requests", "/api/v1/notifications");
        assertThat(seen.get("/api/v1/catalogues")).containsEntry("x-user", "shraddha");
    }

    @Test
    void requestDetailsCombineRequestActivityAndJobs() {
        web.get().uri("/api/v1/bff/requests/REQ-1").header("X-User", "shraddha").exchange()
                .expectStatus().isOk().expectBody()
                .jsonPath("$.request.id").isEqualTo("REQ-1")
                .jsonPath("$.activity").isArray()
                .jsonPath("$.jobs").isArray()
                .jsonPath("$.requesterTeams").exists();
        assertThat(seen).containsKeys("/internal/audit", "/api/v1/provisioning/jobs");
    }

    @Test
    void aServiceRefusalIsPassedBackAndNothingElseIsRead() {
        web.get().uri("/api/v1/bff/requests/REQ-9").header("X-User", "deepesh").exchange()
                .expectStatus().isForbidden().expectBody().jsonPath("$.code").isEqualTo("OPA_DENIED");
        assertThat(seen).doesNotContainKeys("/internal/audit", "/api/v1/provisioning/jobs");
    }

    @Test
    void aggregatesNeedAUser() {
        web.get().uri("/api/v1/bff/dashboard").exchange()
                .expectStatus().isUnauthorized().expectBody().jsonPath("$.code").isEqualTo("NO_USER");
    }
}
