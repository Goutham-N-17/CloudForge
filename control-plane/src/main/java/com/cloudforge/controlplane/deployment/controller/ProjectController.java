package com.cloudforge.controlplane.deployment.controller;

import com.cloudforge.controlplane.deployment.dto.ProjectPageResponse;
import com.cloudforge.controlplane.deployment.service.ProjectReadService;

import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The project list, for the operator token only
 * (OperatorAccessConfiguration). Projects are created by their
 * first deployment.
 */
@RestController
@RequestMapping(
        value = "/api/v1/projects",
        produces = MediaType.APPLICATION_JSON_VALUE
)
public class ProjectController {

    private final ProjectReadService projects;

    public ProjectController(ProjectReadService projects) {
        this.projects = projects;
    }

    @GetMapping
    public ResponseEntity<ProjectPageResponse> list(
            @RequestParam(name = "after", required = false) String after,
            @RequestParam(name = "limit", defaultValue = "100") int limit
    ) {
        return ResponseEntity
                .ok()
                .cacheControl(CacheControl.noStore())
                .body(projects.page(after, limit));
    }
}
