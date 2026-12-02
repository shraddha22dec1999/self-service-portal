package com.mishcon.portal.gateway;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

@RestController
class MeController {
    private final CurrentUser currentUser;
    private final Opa opa;

    MeController(CurrentUser currentUser, Opa opa) {
        this.currentUser = currentUser;
        this.opa = opa;
    }

    /**
     * Who is signed in, and what OPA says about them: role, team, approvers, the menus they get,
     * whether they are away and whether they may see billing.
     */
    @GetMapping("/api/v1/me")
    Mono<JsonNode> me(ServerWebExchange exchange) {
        return currentUser.of(exchange).flatMap(user -> user.isBlank()
                ? Mono.error(BffException.noUser())
                : opa.profile(user).map(profile -> {
                    ObjectNode out = profile.isObject() ? ((ObjectNode) profile).deepCopy()
                            : com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.objectNode();
                    out.put("id", user);
                    return out;
                }));
    }
}
