package com.mishcon.portal.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

class DirectoryTest {
    private final ObjectMapper json = new ObjectMapper();

    @Test
    void listsEveryoneWithNamesAndMarksLeaversAndAdmins() throws Exception {
        JsonNode people = json.readTree("""
                {"shraddha": {"name": "Shraddha Srivastava", "title": "Solution Engineer"},
                 "aman": {"name": "Aman", "title": "Software Engineer"}}""");
        JsonNode teams = json.readTree("""
                {"app_engg": {"name": "Product", "l1": ["manpreet"], "l2": ["amit"], "members": ["shraddha", "priya"]}}""");
        JsonNode platform = json.readTree("""
                {"super_admins": ["super_admin_1"], "leavers": ["aman"]}""");

        JsonNode out = MeController.directory(people, teams, platform);

        assertThat(out.path("people").findValuesAsText("id"))
                .containsExactly("aman", "amit", "manpreet", "priya", "shraddha", "super_admin_1");
        JsonNode aman = out.path("people").get(0);
        assertThat(aman.path("left").asBoolean()).isTrue();
        assertThat(aman.path("name").asText()).isEqualTo("Aman");
        JsonNode priya = out.path("people").get(3);
        assertThat(priya.path("name").asText()).isEqualTo("priya");
        assertThat(priya.path("left").asBoolean()).isFalse();
        assertThat(out.path("people").get(5).path("admin").asBoolean()).isTrue();
        assertThat(out.path("teams").get(0).path("name").asText()).isEqualTo("Product");
    }
}
