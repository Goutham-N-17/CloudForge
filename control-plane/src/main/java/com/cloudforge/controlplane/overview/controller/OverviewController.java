package com.cloudforge.controlplane.overview.controller;

import com.cloudforge.controlplane.overview.dto.OverviewResponse;
import com.cloudforge.controlplane.overview.service.OverviewService;

import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The platform overview of the dashboard, for the operator token
 * only (OperatorAccessConfiguration).
 */
@RestController
@RequestMapping(
        value = "/api/v1/overview",
        produces = MediaType.APPLICATION_JSON_VALUE
)
public class OverviewController {

    private final OverviewService overview;

    public OverviewController(OverviewService overview) {
        this.overview = overview;
    }

    @GetMapping
    public ResponseEntity<OverviewResponse> get(
            @RequestParam(name = "days", defaultValue = "14") int days
    ) {
        return ResponseEntity
                .ok()
                .cacheControl(CacheControl.noStore())
                .body(overview.overview(days));
    }
}
