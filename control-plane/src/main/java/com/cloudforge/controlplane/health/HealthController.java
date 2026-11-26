package com.cloudforge.controlplane.health;

import java.time.Instant;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class HealthController {

    @GetMapping("/health")
    public HealthResponse health() {

        return new HealthResponse(
            "CloudForge Control Plane",
            "UP",
            "0.1.0-SNAPSHOT",
            Instant.now()
        );
    }

    public record HealthResponse(
        String service,
        String status,
        String version,
        Instant timestamp
    ) {}
}
