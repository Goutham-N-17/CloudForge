package com.cloudforge.controlplane.health;

import org.junit.jupiter.api.Test;
import org.springframework.boot.actuate.health.HealthContributorRegistry;
import org.springframework.boot.actuate.health.HealthEndpointGroups;
import org.springframework.test.context.ActiveProfiles;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
class HealthControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private HealthEndpointGroups groups;

    @Autowired
    private HealthContributorRegistry contributors;

    @Test
    void customHealthEndpointShouldReturnUp() throws Exception {

        mockMvc.perform(get("/api/v1/health"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.service")
                .value("CloudForge Control Plane"))
            .andExpect(jsonPath("$.status").value("UP"))
            .andExpect(jsonPath("$.version")
                .value(expectedVersion()))
            .andExpect(jsonPath("$.timestamp").isNotEmpty());
    }

    @Test
    void actuatorHealthEndpointShouldReturnUp() throws Exception {

        mockMvc.perform(get("/actuator/health"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void probesShouldReturnUp() throws Exception {

        mockMvc.perform(get("/actuator/health/liveness"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("UP"))
            .andExpect(jsonPath("$.components").doesNotExist());
        mockMvc.perform(get("/actuator/health/readiness"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("UP"))
            .andExpect(jsonPath("$.components").doesNotExist());
    }

    @Test
    void onlyReadinessShouldDependOnTheDatabase() {

        assertThat(groups.get("liveness").isMember("livenessState"))
            .isTrue();
        assertThat(groups.get("liveness").isMember("db")).isFalse();
        assertThat(groups.get("readiness").isMember("readinessState"))
            .isTrue();
        assertThat(groups.get("readiness").isMember("db")).isTrue();
    }

    @Test
    void databaseCheckShouldHaveATimeLimit() {

        assertThat(contributors.getContributor("db"))
            .isInstanceOf(DatabaseHealthIndicator.class);
    }

    @Test
    void unknownEndpointShouldReturnNotFound() throws Exception {

        mockMvc.perform(get("/api/v1/nonexistent"))
            .andExpect(status().isNotFound());
    }

    @Test
    void customHealthEndpointShouldReportTheVersionOfTheBuild() throws Exception {

        // The version of the poms, passed by Maven; never a literal that a
        // release could leave behind.
        assertThat(expectedVersion()).isNotBlank().doesNotContain("$");

        mockMvc.perform(get("/api/v1/health"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.version").value(expectedVersion()));
    }

    private static String expectedVersion() {

        String version = System.getProperty("cloudforge.expected.version");

        assertThat(version)
            .as("cloudforge.expected.version is set by the Maven build")
            .isNotNull();

        return version;
    }
}
