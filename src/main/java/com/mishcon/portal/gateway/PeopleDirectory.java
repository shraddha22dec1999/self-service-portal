package com.mishcon.portal.gateway;

import static com.mishcon.portal.gateway.Downstream.get;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

/**
 * Everyone the portal knows, and where they stand. Names, titles, teams and start dates come from
 * the people register (people-service publishes it to OPA as data.people; teams also come from the
 * member lists in data.teams). Whether someone is leaving or has left comes from their leaver
 * journey in request-service, or from the register when HR records it.
 *
 * <ul>
 *   <li>left: the register says so, their leaver journey's access removal is done, or their last
 *       working day has passed</li>
 *   <li>leaving: a resignation is waiting for approval or approved</li>
 *   <li>joining: the register says they are joining and they have not left</li>
 *   <li>active: everyone else</li>
 * </ul>
 * People whose offer was withdrawn are left out.
 */
@Component
class PeopleDirectory {
    private final Downstream svc;
    private final Opa opa;

    PeopleDirectory(Downstream svc, Opa opa) {
        this.svc = svc;
        this.opa = opa;
    }

    record Person(String id, String name, String title, List<String> teams, String status,
                  String lastWorkingDay, String leaverRequestId, String joinerRequestId, String joinerStatus,
                  String startDate) {}

    Mono<List<Person>> everyone() {
        return Mono.zip(opa.data("people"), opa.data("teams"),
                get(svc.requests, b -> b.path("/api/v1/requests/internal/lifecycle").build(), null))
                .map(t -> build(t.getT1(), t.getT2(), t.getT3(), Instant.now()));
    }

    Mono<Person> one(String id) {
        return everyone().map(all -> all.stream().filter(p -> p.id().equals(id)).findFirst()
                .orElse(new Person(id, id, "", List.of(), "active", null, null, null, null, null)));
    }

    static List<Person> build(JsonNode people, JsonNode teams, JsonNode journeys, Instant now) {
        Map<String, List<String>> teamsOf = new LinkedHashMap<>();
        teams.fields().forEachRemaining(team -> team.getValue().path("members").forEach(m ->
                teamsOf.computeIfAbsent(m.asText(), k -> new ArrayList<>()).add(team.getValue().path("name").asText())));
        List<Person> out = new ArrayList<>();
        people.fields().forEachRemaining(entry -> {
            String id = entry.getKey();
            JsonNode p = entry.getValue();
            String status = p.path("status").asText("active");
            if (status.equals("withdrawn")) {
                return;
            }
            List<String> teamNames = new ArrayList<>(teamsOf.getOrDefault(id, List.of()));
            p.path("teams").forEach(t -> {
                String name = teams.path(t.asText()).path("name").asText(t.asText());
                if (!teamNames.contains(name)) {
                    teamNames.add(name);
                }
            });
            JsonNode leaver = latest(journeys, id, "LEAVER");
            JsonNode joiner = latest(journeys, id, "JOINER");
            if (status.equals("left")) {
                // HR's record wins: nothing a journey says brings them back.
            } else if (leaver != null) {
                String s = leaver.path("status").asText();
                Instant ends = leaver.hasNonNull("accessEndsAt") ? Instant.parse(leaver.path("accessEndsAt").asText()) : null;
                boolean left = s.equals("REVOKED") || s.equals("ACTIVE") && ends != null && !ends.isAfter(now);
                status = left ? "left" : "leaving";
            }
            out.add(new Person(id, p.path("name").asText(id), p.path("title").asText(""),
                    teamNames, status,
                    leaver == null ? null : leaver.path("date").asText(null),
                    leaver == null ? null : leaver.path("requestId").asText(null),
                    joiner == null ? null : joiner.path("requestId").asText(null),
                    joiner == null ? null : joiner.path("status").asText(null),
                    p.path("startDate").asText(null)));
        });
        out.sort(Comparator.comparing(Person::name, String.CASE_INSENSITIVE_ORDER));
        return out;
    }

    /** The newest journey of that kind still in play: waiting, approved or done. Rejected and cancelled ones do not count. */
    private static JsonNode latest(JsonNode journeys, String person, String kind) {
        for (JsonNode j : journeys) {
            String s = j.path("status").asText();
            if (j.path("person").asText().equals(person) && j.path("journey").asText().equals(kind)
                    && !s.equals("REJECTED") && !s.equals("CANCELLED") && !(kind.equals("LEAVER") && s.equals("FAILED"))) {
                return j;
            }
        }
        return null;
    }
}
