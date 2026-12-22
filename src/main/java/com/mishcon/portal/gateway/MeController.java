package com.mishcon.portal.gateway;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

@RestController
class MeController {
    private final CurrentUser currentUser;
    private final Opa opa;
    private final PeopleDirectory people;

    MeController(CurrentUser currentUser, Opa opa, PeopleDirectory people) {
        this.currentUser = currentUser;
        this.opa = opa;
        this.people = people;
    }

    /**
     * Who is signed in, and what OPA says about them: role, team, approvers, the menus they get,
     * whether they are away and whether they may see billing.
     */
    @GetMapping("/api/v1/me")
    Mono<JsonNode> me(ServerWebExchange exchange) {
        return currentUser.of(exchange).flatMap(user -> user.isBlank()
                ? Mono.error(BffException.noUser())
                : Mono.zip(opa.profile(user), people.one(user)).map(t -> {
                    JsonNode profile = t.getT1();
                    ObjectNode out = profile.isObject() ? ((ObjectNode) profile).deepCopy()
                            : com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.objectNode();
                    out.put("id", user);
                    // active, joining, leaving or left. The UI ends the session of someone who left.
                    out.put("employment", t.getT2().status());
                    out.put("lastWorkingDay", t.getT2().lastWorkingDay());
                    return out;
                }));
    }

    /**
     * Everyone in the people register with their status. Locally this fills the demo sign-in
     * list; with SSO on it needs a signed-in user like every other call.
     */
    @GetMapping("/api/v1/people")
    Mono<List<PeopleDirectory.Person>> people() {
        return people.everyone();
    }
}
