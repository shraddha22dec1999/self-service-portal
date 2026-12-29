package com.mishcon.portal.gateway;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.HashSet;
import java.util.Set;
import java.util.TreeSet;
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
                            : JsonNodeFactory.instance.objectNode();
                    out.put("id", user);
                    return out;
                }));
    }

    /**
     * Everyone the portal knows, for the sign-in list and the people pickers, and the teams.
     * Comes from OPA data: people (names and titles), teams, platform.super_admins and
     * platform.leavers. Changes as joiners and leavers are approved. Needs no X-User, because the
     * sign-in page shows it before anyone has signed in (with SSO on, a token is still required).
     */
    @GetMapping("/api/v1/directory")
    Mono<JsonNode> directory() {
        return Mono.zip(opa.data("people"), opa.data("teams"), opa.data("platform")).map(t -> directory(t.getT1(), t.getT2(), t.getT3()));
    }

    static JsonNode directory(JsonNode people, JsonNode teams, JsonNode platform) {
        Set<String> leavers = new HashSet<>();
        platform.path("leavers").forEach(n -> leavers.add(n.asText()));
        Set<String> admins = new HashSet<>();
        platform.path("super_admins").forEach(n -> admins.add(n.asText()));

        // Everyone named anywhere: in people, on a team, or a super admin.
        Set<String> ids = new TreeSet<>(admins);
        people.fieldNames().forEachRemaining(ids::add);
        teams.fields().forEachRemaining(e -> {
            for (String k : new String[] {"l1", "l2", "members"}) e.getValue().path(k).forEach(n -> ids.add(n.asText()));
        });

        ObjectNode out = JsonNodeFactory.instance.objectNode();
        ArrayNode list = out.putArray("people");
        for (String id : ids) {
            JsonNode p = people.path(id);
            ObjectNode o = list.addObject();
            o.put("id", id);
            o.put("name", p.path("name").asText(id));
            o.put("title", p.path("title").asText(""));
            o.put("admin", admins.contains(id));
            o.put("left", leavers.contains(id));
            ArrayNode personTeams = o.putArray("teamIds");
            teams.fields().forEachRemaining(e -> {
                for (String role : new String[] {"l1", "l2", "members"}) {
                    if (contains(e.getValue().path(role), id)) {
                        personTeams.add(e.getKey());
                        break;
                    }
                }
            });
        }
        ArrayNode teamList = out.putArray("teams");
        teams.fields().forEachRemaining(e -> teamList.addObject().put("id", e.getKey())
                .put("name", e.getValue().path("name").asText(e.getKey())));
        return out;
    }

    private static boolean contains(JsonNode values, String expected) {
        for (JsonNode value : values) {
            if (expected.equals(value.asText())) return true;
        }
        return false;
    }
}
