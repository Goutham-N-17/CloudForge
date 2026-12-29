package com.cloudforge.controlplane.health;

import java.time.Instant;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.info.BuildProperties;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class HealthController {

    static final String UNKNOWN_VERSION = "unknown";

    private final String version;

    /**
     * The version comes from META-INF/build-info.properties, written by
     * the build, so a release never reports the version of an earlier one.
     */
    public HealthController(ObjectProvider<BuildProperties> buildProperties) {

        BuildProperties build = buildProperties.getIfAvailable();

        this.version = build == null || build.getVersion() == null
            ? UNKNOWN_VERSION
            : build.getVersion();
    }

    @GetMapping("/health")
    public HealthResponse health() {

        return new HealthResponse(
            "CloudForge Control Plane",
            "UP",
            version,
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
