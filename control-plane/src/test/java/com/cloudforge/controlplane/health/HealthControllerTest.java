package com.cloudforge.controlplane.health;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.ActiveProfiles;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
class HealthControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void customHealthEndpointShouldReturnUp() throws Exception {

        mockMvc.perform(get("/api/v1/health"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.service")
                .value("CloudForge Control Plane"))
            .andExpect(jsonPath("$.status").value("UP"))
            .andExpect(jsonPath("$.version")
                .value("0.1.0-SNAPSHOT"))
            .andExpect(jsonPath("$.timestamp").isNotEmpty());
    }

    @Test
    void actuatorHealthEndpointShouldReturnUp() throws Exception {

        mockMvc.perform(get("/actuator/health"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void unknownEndpointShouldReturnNotFound() throws Exception {

        mockMvc.perform(get("/api/v1/nonexistent"))
            .andExpect(status().isNotFound());
    }
}
