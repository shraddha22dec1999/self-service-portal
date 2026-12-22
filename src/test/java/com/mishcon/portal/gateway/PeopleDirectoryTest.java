package com.mishcon.portal.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class PeopleDirectoryTest {
    static final ObjectMapper JSON = new ObjectMapper();
    static final Instant NOW = Instant.parse("2026-12-21T12:00:00Z");

    static JsonNode json(String text) throws Exception {
        return JSON.readTree(text.replace('\'', '"'));
    }

    @Test
    void statusComesFromTheRegisterAndTheJourneys() throws Exception {
        JsonNode people = json("{'ishaan':{'name':'Ishaan','title':'Graduate','status':'joining'},"
                + "'shreya':{'name':'Shreya','title':'Engineer','status':'active'},"
                + "'aman':{'name':'Aman','title':'Engineer','status':'active'},"
                + "'deepesh':{'name':'Deepesh','title':'Engineer','status':'active'},"
                + "'priya':{'name':'Priya','title':'Analyst','status':'active'}}");
        JsonNode teams = json("{'app_engg':{'name':'Product','members':['ishaan','shreya','aman','deepesh']},"
                + "'finance':{'name':'Finance','members':['priya']}}");
        JsonNode journeys = json("["
                + "{'person':'shreya','journey':'LEAVER','requestId':'REQ-9','status':'REVOKED','date':'2026-12-20'},"
                + "{'person':'aman','journey':'LEAVER','requestId':'REQ-8','status':'ACTIVE','date':'2026-12-28',"
                + "  'accessEndsAt':'2026-12-29T00:00:00Z'},"
                + "{'person':'deepesh','journey':'LEAVER','requestId':'REQ-7','status':'ACTIVE','date':'2026-12-19',"
                + "  'accessEndsAt':'2026-12-20T00:00:00Z'},"
                + "{'person':'priya','journey':'LEAVER','requestId':'REQ-6','status':'REJECTED','date':'2026-12-30'},"
                + "{'person':'ishaan','journey':'JOINER','requestId':'REQ-5','status':'ACTIVE','date':'2027-01-04'}]");

        Map<String, PeopleDirectory.Person> byId = PeopleDirectory.build(people, teams, journeys, NOW).stream()
                .collect(Collectors.toMap(PeopleDirectory.Person::id, p -> p));

        assertThat(byId.get("ishaan").status()).isEqualTo("joining");
        assertThat(byId.get("ishaan").joinerRequestId()).isEqualTo("REQ-5");
        assertThat(byId.get("shreya").status()).isEqualTo("left");
        assertThat(byId.get("aman").status()).isEqualTo("leaving");
        assertThat(byId.get("aman").lastWorkingDay()).isEqualTo("2026-12-28");
        assertThat(byId.get("deepesh").status()).as("last day has passed").isEqualTo("left");
        assertThat(byId.get("priya").status()).as("resignation rejected").isEqualTo("active");
        assertThat(byId.get("priya").teams()).isEqualTo(List.of("Finance"));
    }

    @Test
    void theRegisterAddsTeamsAndCanSayWhoLeftOrWithdrew() throws Exception {
        JsonNode people = json("{'zoe':{'name':'Zoe','title':'Payroll','status':'joining','teams':['finance'],"
                + "  'startDate':'2027-01-04'},"
                + "'priya':{'name':'Priya','title':'Analyst','status':'active','teams':['finance','cloud']},"
                + "'omar':{'name':'Omar','title':'Analyst','status':'left','teams':[]},"
                + "'yan':{'name':'Yan','title':'Analyst','status':'withdrawn','teams':[]}}");
        JsonNode teams = json("{'finance':{'name':'Finance','members':['priya','omar']},'cloud':{'name':'Cloud','members':[]}}");
        JsonNode journeys = json("[{'person':'omar','journey':'LEAVER','requestId':'REQ-4','status':'PENDING_APPROVAL',"
                + "'date':'2027-01-30'}]");

        Map<String, PeopleDirectory.Person> byId = PeopleDirectory.build(people, teams, journeys, NOW).stream()
                .collect(Collectors.toMap(PeopleDirectory.Person::id, p -> p));

        assertThat(byId.get("zoe").teams()).isEqualTo(List.of("Finance"));
        assertThat(byId.get("zoe").startDate()).isEqualTo("2027-01-04");
        assertThat(byId.get("priya").teams()).as("no duplicates").isEqualTo(List.of("Finance", "Cloud"));
        assertThat(byId.get("omar").status()).as("HR says left, whatever the journey says").isEqualTo("left");
        assertThat(byId).doesNotContainKey("yan");
    }
}
