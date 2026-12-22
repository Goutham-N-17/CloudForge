package com.cloudforge.controlplane.monitoring.controller;

import io.micrometer.prometheusmetrics.PrometheusMeterRegistry;

import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Metrics of the Control Plane for a monitoring client that holds
 * the monitoring token.
 */
@RestController
@RequestMapping("/api/v1/monitoring")
public class MonitoringController {

    /** Version 0.0.4 of the Prometheus text format. */
    static final MediaType PROMETHEUS_TEXT = MediaType.parseMediaType(
            "text/plain;version=0.0.4;charset=utf-8"
    );

    private final PrometheusMeterRegistry registry;

    public MonitoringController(PrometheusMeterRegistry registry) {
        this.registry = registry;
    }

    @GetMapping("/metrics")
    public ResponseEntity<String> metrics() {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .contentType(PROMETHEUS_TEXT)
                .body(registry.scrape());
    }
}
