package com.mishcon.portal.gateway;

import static com.mishcon.portal.gateway.Downstream.get;
import static com.mishcon.portal.gateway.Downstream.send;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.NullNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * Screen-shaped endpoints for the UI. Each one combines several services (and OPA) into one
 * response so the browser makes one call per screen. Calls made for a user carry that user's
 * X-User, so the services and OPA still decide what the user may see.
 */
@RestController
@RequestMapping("/api/v1/bff")
class BffController {
    private static final String LEAVER_JOURNEY = "Leaver journey";
    private static final Set<String> JOURNEYS = Set.of("Joiner journey", LEAVER_JOURNEY);

    private final Downstream svc;
    private final Opa opa;
    private final CurrentUser currentUser;
    private final ObjectMapper json;
    private final AuditEvents audit;

    BffController(Downstream svc, Opa opa, CurrentUser currentUser, ObjectMapper json, AuditEvents audit) {
        this.svc = svc;
        this.opa = opa;
        this.currentUser = currentUser;
        this.json = json;
        this.audit = audit;
    }

    // ---- catalogue screens --------------------------------------------------------

    /** Every catalogue the user can see, each with its capability cards (for the grid and search). */
    @GetMapping("/catalogues")
    Mono<JsonNode> catalogues(ServerWebExchange exchange) {
        return user(exchange).flatMap(this::cataloguesFor);
    }

    /** Home screen: catalogues with cards, my requests, my approval queue and my notifications. */
    @GetMapping("/dashboard")
    Mono<Map<String, Object>> dashboard(ServerWebExchange exchange) {
        return user(exchange).flatMap(user -> Mono.zip(
                cataloguesFor(user),
                get(svc.requests, b -> b.path("/api/v1/requests").queryParam("scope", "mine").build(), user),
                get(svc.requests, b -> b.path("/api/v1/requests").queryParam("scope", "approvals").build(), user),
                get(svc.notifications, b -> b.path("/api/v1/notifications").build(), user)
        ).map(t -> {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("catalogues", t.getT1());
            out.put("mine", t.getT2());
            out.put("approvals", t.getT3());
            out.put("notifications", t.getT4());
            out.put("generatedAt", Instant.now());
            return out;
        }));
    }

    /**
     * Service details: what the catalogue provides, its tools, who runs it (team from OPA) and,
     * when OPA allows, its billing.
     */
    @GetMapping("/catalogues/{id}/details")
    Mono<JsonNode> serviceDetails(@PathVariable String id, ServerWebExchange exchange) {
        return user(exchange).flatMap(user ->
                get(svc.catalog, b -> b.path("/api/v1/catalogues/{id}/service-details").build(id), user)
                        .flatMap(details -> Mono.zip(opa.data("catalogs"), opa.data("teams"), opa.data("platform"),
                                billing(id, user)).map(t -> {
                            ObjectNode out = ((ObjectNode) details).deepCopy();
                            JsonNode cat = details.path("catalogue");
                            String teamId = t.getT1().path(id).path("team").asText("");
                            JsonNode team = teamId.isEmpty() ? NullNode.getInstance() : t.getT2().path(teamId);
                            Set<String> away = strings(t.getT3().path("inactive"));

                            Map<String, List<String>> roles = new LinkedHashMap<>();
                            addRole(roles, cat.path("creator").asText(""), "Catalogue owner");
                            addRole(roles, cat.path("l1").asText(""), "L1 approver");
                            addRole(roles, cat.path("l2").asText(""), "L2 approver");
                            team.path("members").forEach(m -> addRole(roles, m.asText(), "Team member"));
                            ArrayNode people = out.putArray("people");
                            roles.forEach((person, r) -> {
                                ObjectNode p = people.addObject();
                                p.put("id", person);
                                r.forEach(p.putArray("roles")::add);
                                p.put("away", away.contains(person));
                            });

                            if (team.isObject()) {
                                ObjectNode tn = out.putObject("team");
                                tn.put("id", teamId);
                                tn.set("name", team.path("name"));
                                tn.set("l1", team.path("l1"));
                                tn.set("l2", team.path("l2"));
                            } else {
                                out.putNull("team");
                            }
                            out.set("superAdmins", t.getT3().path("super_admins"));
                            out.set("billingAllowed", t.getT4().path("allowed"));
                            out.set("billing", t.getT4().path("billing"));
                            return (JsonNode) out;
                        })));
    }

    // ---- request screens -----------------------------------------------------------

    /**
     * Request screen: the request, its audit activity, its provisioning jobs, the catalogue's
     * approvers and the requester's team. The request is read first, so OPA's "view" check runs
     * before anything else is returned.
     */
    @GetMapping("/requests/{id}")
    Mono<Map<String, Object>> request(@PathVariable String id, ServerWebExchange exchange) {
        return user(exchange).flatMap(user ->
                get(svc.requests, b -> b.path("/api/v1/requests/{id}").build(id), user).flatMap(request -> {
                    String requestId = request.path("id").asText(id);
                    String catalogueId = request.path("catalogueId").asText("");
                    String capability = request.path("capability").asText("");
                    // Same OPA rule as the revoke endpoint below, so the button shows only for
                    // HR, the requester's own L1 or L2, and super admins.
                    Mono<Boolean> canRevoke = LEAVER_JOURNEY.equals(capability)
                            ? opa.allow(Map.of("action", "revoke", "user", user,
                                    "requester", request.path("requester").asText(""),
                                    "catalog", catalogueId, "capability", capability))
                            : Mono.just(false);
                    return Mono.zip(
                            get(svc.audit, b -> b.path("/internal/audit").queryParam("requestId", requestId).build(), null),
                            get(svc.provisioning, b -> b.path("/api/v1/provisioning/jobs")
                                    .queryParam("requestId", requestId).build(), user),
                            get(svc.catalog, b -> b.path("/api/v1/catalogues/internal/{id}").build(catalogueId), null)
                                    .map(d -> d.path("catalogue"))
                                    .onErrorReturn(DownstreamException.class, NullNode.getInstance()),
                            opa.profile(request.path("requester").asText("")),
                            canRevoke
                    ).map(t -> {
                        Map<String, Object> out = new LinkedHashMap<>();
                        out.put("request", request);
                        out.put("activity", t.getT1());
                        out.put("jobs", t.getT2());
                        out.put("catalogue", t.getT3());
                        JsonNode teams = t.getT4().path("teams");
                        out.put("requesterTeams", teams.isArray() ? teams : json.createArrayNode());
                        out.put("canRevoke", t.getT5());
                        return out;
                    }).flatMap(out -> JOURNEYS.contains(capability)
                            ? journey(requestId, user).map(j -> {
                                out.put("journey", j);
                                return out;
                            })
                            : Mono.just(out));
                }));
    }

    /**
     * What a joiner or leaver journey did: the requests it raised (joiner), the requests it
     * revoked or cancelled (leaver), and its KTs, each with whether this user may mark it complete.
     */
    private Mono<Map<String, Object>> journey(String requestId, String user) {
        return Mono.zip(
                get(svc.requests, b -> b.path("/api/v1/requests/{id}/journey").build(requestId), user),
                get(svc.provisioning, b -> b.path("/api/v1/provisioning/journeys/{id}/kts").build(requestId), null)
        ).flatMap(t -> Flux.fromIterable(t.getT2())
                .concatMap(kt -> (kt.path("status").asText().equals("CANCELLED") ? Mono.just(false)
                        : opa.allow(Map.of("action", "complete_kt", "user", user,
                                "attendee", kt.path("attendee").asText(""), "trainer", kt.path("trainer").asText(""))))
                        .map(can -> {
                            ObjectNode copy = ((ObjectNode) kt).deepCopy();
                            copy.put("canComplete", can);
                            return (JsonNode) copy;
                        }))
                .collectList()
                .map(kts -> {
                    Map<String, Object> out = new LinkedHashMap<>();
                    out.put("raised", t.getT1().path("raised"));
                    out.put("closed", t.getT1().path("closed"));
                    out.put("kts", kts);
                    return out;
                }));
    }

    public record KtCompletion(String kt, boolean completed, String evidence) {}

    /**
     * Mark a journey's KT complete (or open again). The trainer, the attendee's L1 or L2, the
     * People team or a super admin may: OPA's complete_kt rule. A group membership waiting only
     * for this KT is granted straight after.
     */
    @PostMapping("/requests/{id}/kts")
    Mono<JsonNode> completeKt(@PathVariable String id, @RequestBody KtCompletion in, ServerWebExchange exchange) {
        if (in.kt() == null || in.kt().isBlank()) {
            return Mono.error(new BffException(HttpStatus.BAD_REQUEST, "KT_REQUIRED", "Say which KT"));
        }
        return user(exchange).flatMap(user ->
                get(svc.requests, b -> b.path("/api/v1/requests/{id}").build(id), user).flatMap(request ->
                        get(svc.provisioning, b -> b.path("/api/v1/provisioning/journeys/{id}/kts").build(id), null)
                                .flatMap(kts -> {
                                    JsonNode kt = null;
                                    for (JsonNode k : kts) {
                                        if (k.path("name").asText().equalsIgnoreCase(in.kt().trim())) kt = k;
                                    }
                                    if (kt == null) {
                                        return Mono.error(new BffException(HttpStatus.NOT_FOUND, "NOT_FOUND",
                                                "KT " + in.kt() + " is not on " + id));
                                    }
                                    String name = kt.path("name").asText();
                                    return opa.require(Map.of("action", "complete_kt", "user", user,
                                                    "attendee", kt.path("attendee").asText(""),
                                                    "trainer", kt.path("trainer").asText("")),
                                                    "Only the trainer, the attendee's manager or the People team can mark this KT")
                                            .then(send(svc.provisioning, HttpMethod.PUT,
                                                    b -> b.path("/api/v1/provisioning/journeys/{id}/kts/{kt}").build(id, name),
                                                    user, Map.of("completed", in.completed(),
                                                            "evidence", in.evidence() == null ? "" : in.evidence())));
                                })));
    }

    /** The signed-in person's joiner or leaver plan, for the preview on the form. */
    @GetMapping("/journey-plan")
    Mono<JsonNode> journeyPlan(@RequestParam String kind, ServerWebExchange exchange) {
        if (!kind.equals("joiner") && !kind.equals("leaver")) {
            return Mono.error(new BffException(HttpStatus.BAD_REQUEST, "BAD_KIND", "kind must be joiner or leaver"));
        }
        return user(exchange).flatMap(user -> opa.plan(kind, user));
    }

    /** HR or the employee's manager can immediately revoke a leaver journey. */
    @PostMapping("/requests/{id}/revoke")
    Mono<JsonNode> revokeLeaver(@PathVariable String id, ServerWebExchange exchange) {
        return user(exchange).flatMap(user ->
                get(svc.requests, b -> b.path("/api/v1/requests/{id}").build(id), user).flatMap(request -> {
                    String requester = request.path("requester").asText("");
                    String catalogue = request.path("catalogueId").asText("");
                    String capability = request.path("capability").asText("");
                    return opa.require(Map.of("action", "revoke", "user", user, "requester", requester,
                                    "catalog", catalogue, "capability", capability),
                            "Only HR or the employee's manager can revoke a leaver journey")
                            .then(send(svc.provisioning,
                                    HttpMethod.POST,
                                    b -> b.path("/api/v1/provisioning/revocations").build(),
                                    null,
                                    Map.of("requestId", id)));
                }));
    }

    // ---- audit ------------------------------------------------------------------------

    /**
     * The audit log as this user may see it: everything for super admins, otherwise entries they
     * wrote or that belong to requests they are involved in. Plus the chain check.
     */
    @GetMapping("/audit")
    Mono<JsonNode> audit(ServerWebExchange exchange) {
        return user(exchange).flatMap(user -> opa.allow(Map.of("action", "admin", "user", user)).flatMap(admin -> {
            Mono<JsonNode> all = get(svc.audit, b -> b.path("/api/v1/audit").build(), null);
            Mono<JsonNode> entries = admin ? all : Mono.zip(all,
                    get(svc.requests, b -> b.path("/api/v1/requests").queryParam("scope", "involved").build(), user)
            ).map(t -> {
                Set<String> ids = new HashSet<>();
                t.getT2().forEach(r -> ids.add(r.path("id").asText()));
                ArrayNode mine = json.createArrayNode();
                t.getT1().forEach(e -> {
                    if (user.equals(e.path("actor").asText()) || ids.contains(e.path("requestId").asText())) {
                        mine.add(e);
                    }
                });
                return mine;
            });
            return Mono.zip(entries, get(svc.audit, b -> b.path("/api/v1/audit/verify").build(), null)).map(t -> {
                ObjectNode out = json.createObjectNode();
                out.put("scope", admin ? "all" : "mine");
                out.set("entries", t.getT1());
                out.set("verification", t.getT2());
                return out;
            });
        }));
    }

    // ---- OPA configuration -------------------------------------------------------------

    /** What OPA holds today, for the OPA configuration page. Needs the "opa" menu. */
    /** Teams and their approvers, for pickers such as the joiner registration form. */
    @GetMapping("/teams")
    Mono<List<Map<String, Object>>> teams(ServerWebExchange exchange) {
        return user(exchange).then(opa.data("teams")).map(teams -> {
            List<Map<String, Object>> out = new ArrayList<>();
            teams.fields().forEachRemaining(e -> out.add(Map.of("id", e.getKey(),
                    "name", e.getValue().path("name").asText(e.getKey()),
                    "l1", strings(e.getValue().path("l1")).stream().toList(),
                    "l2", strings(e.getValue().path("l2")).stream().toList())));
            out.sort(java.util.Comparator.comparing(m -> String.valueOf(m.get("name"))));
            return out;
        });
    }

    @GetMapping("/opa")
    Mono<JsonNode> opaConfig(ServerWebExchange exchange) {
        return user(exchange).flatMap(user ->
                opa.require(Map.of("action", "menu", "user", user, "menu", "opa"), "You cannot see the OPA configuration")
                        .then(Mono.zip(opa.data("platform"), opa.data("teams"), opa.data("catalogs"), opa.data("nav")))
                        .flatMap(t -> {
                            List<String> ids = new ArrayList<>();
                            t.getT3().fieldNames().forEachRemaining(ids::add);
                            return Flux.fromIterable(ids)
                                    .flatMap(cid -> get(svc.catalog, b -> b.path("/api/v1/catalogues/internal/{id}").build(cid), null)
                                            .map(d -> Map.entry(cid, d.path("catalogue").path("name").asText(cid)))
                                            .onErrorReturn(DownstreamException.class, Map.entry(cid, cid)))
                                    .collectMap(Map.Entry::getKey, Map.Entry::getValue)
                                    .map(names -> {
                                        ObjectNode out = json.createObjectNode();
                                        out.set("platform", t.getT1());
                                        out.set("teams", t.getT2());
                                        out.set("catalogs", t.getT3());
                                        out.set("nav", t.getT4());
                                        out.set("catalogueNames", json.valueToTree(names));
                                        return (JsonNode) out;
                                    });
                        }));
    }

    // ---- approver availability ------------------------------------------------------------

    record AvailabilityChange(boolean away) {}

    /**
     * Mark an approver away or available. OPA decides who may (the approver, or a super admin).
     * The change is written to OPA's data.platform.inactive, audited, and waiting steps are
     * re-routed straight away. Read-modify-write: two changes at the same instant can race.
     */
    @PutMapping("/availability/{target}")
    Mono<Map<String, Object>> availability(@PathVariable String target, @RequestBody AvailabilityChange change,
                                           ServerWebExchange exchange) {
        return user(exchange).flatMap(user ->
                opa.require(Map.of("action", "set_availability", "user", user, "target", target),
                                "You can only change your own availability")
                        .then(opa.data("platform/inactive"))
                        .flatMap(list -> {
                            Set<String> inactive = new LinkedHashSet<>(strings(list));
                            boolean changed = change.away() ? inactive.add(target) : inactive.remove(target);
                            if (!changed) {
                                return Mono.just(0);
                            }
                            String state = change.away() ? "away" : "available";
                            return opa.put("platform/inactive", inactive)
                                    .then(audit.publish(user, "approver." + state, target + " marked " + state))
                                    .then(send(svc.requests, HttpMethod.POST,
                                            b -> b.path("/api/v1/requests/internal/reroute").build(), null, Map.of()))
                                    .map(r -> r.path("rerouted").asInt(0));
                        })
                        .map(rerouted -> {
                            Map<String, Object> out = new LinkedHashMap<>();
                            out.put("user", target);
                            out.put("away", change.away());
                            out.put("rerouted", rerouted);
                            return out;
                        }));
    }

    // ---- helpers ------------------------------------------------------------------------

    private Mono<String> user(ServerWebExchange exchange) {
        return currentUser.of(exchange).flatMap(user -> user.isBlank()
                ? Mono.error(BffException.noUser())
                : Mono.just(user));
    }

    /** Catalogue summaries, each with a "capabilities" array. Fetched in parallel, list order kept. */
    private Mono<JsonNode> cataloguesFor(String user) {
        return get(svc.catalog, b -> b.path("/api/v1/catalogues").build(), user).flatMap(list ->
                Flux.fromIterable(list)
                        .flatMapSequential(summary -> get(svc.catalog,
                                b -> b.path("/api/v1/catalogues/{id}").build(summary.path("id").asText()), user)
                                .map(detail -> {
                                    ObjectNode c = ((ObjectNode) summary).deepCopy();
                                    c.set("capabilities", detail.path("capabilities"));
                                    return (JsonNode) c;
                                }))
                        .collectList()
                        .map(items -> (JsonNode) json.createArrayNode().addAll(items)));
    }

    /** {allowed, billing}. A 403 from the catalogue service means "not for you", not an error. */
    private Mono<JsonNode> billing(String id, String user) {
        return get(svc.catalog, b -> b.path("/api/v1/catalogues/{id}/billing").build(id), user)
                .map(b -> (JsonNode) json.createObjectNode().put("allowed", true).set("billing", b))
                .onErrorResume(DownstreamException.class, e -> Mono.just(json.createObjectNode()
                        .put("allowed", e.status.value() != HttpStatus.FORBIDDEN.value())
                        .set("billing", NullNode.getInstance())));
    }

    private static void addRole(Map<String, List<String>> roles, String person, String role) {
        if (!person.isBlank()) {
            roles.computeIfAbsent(person, k -> new ArrayList<>()).add(role);
        }
    }

    private static Set<String> strings(JsonNode array) {
        Set<String> out = new LinkedHashSet<>();
        array.forEach(n -> out.add(n.asText()));
        return out;
    }
}
