
package com.cloudforge.controlplane.node.controller;

import com.cloudforge.controlplane.auth.web.BearerCredentialExtractor;

import com.cloudforge.controlplane.node.dto.NodeRegistrationRequest;
import com.cloudforge.controlplane.node.dto.NodeRegistrationResponse;
import com.cloudforge.controlplane.node.dto.NodeHeartbeatRequest;
import com.cloudforge.controlplane.node.dto.NodeHeartbeatResponse;

import com.cloudforge.controlplane.node.service.NodeRegistrationService;
import com.cloudforge.controlplane.node.service.NodeHeartbeatService;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping(
        value = "/api/v1/agents",
        produces = MediaType.APPLICATION_JSON_VALUE
)
public class AgentController {

    private final NodeRegistrationService registrationService;

    private final NodeHeartbeatService heartbeatService;

    private final BearerCredentialExtractor credentialExtractor;


    public AgentController(
            NodeRegistrationService registrationService,
            NodeHeartbeatService heartbeatService,
            BearerCredentialExtractor credentialExtractor
    ) {

        this.registrationService = registrationService;

        this.heartbeatService = heartbeatService;

        this.credentialExtractor = credentialExtractor;
    }


    @PostMapping(
            value = "/register",
            consumes = MediaType.APPLICATION_JSON_VALUE
    )
    public ResponseEntity<NodeRegistrationResponse> register(
            @Valid @RequestBody NodeRegistrationRequest request
    ) {

        NodeRegistrationResponse response =
                registrationService.register(request);

        return ResponseEntity
                .status(HttpStatus.CREATED)
                .cacheControl(CacheControl.noStore())
                .body(response);
    }


    @PostMapping(
            value = "/{nodeId}/heartbeat",
            consumes = MediaType.APPLICATION_JSON_VALUE
    )
    public ResponseEntity<NodeHeartbeatResponse> heartbeat(
            @PathVariable("nodeId") UUID nodeId,
            @Valid @RequestBody NodeHeartbeatRequest request,
            HttpServletRequest servletRequest
    ) {

        String rawCredential =
                credentialExtractor.extract(servletRequest);

        NodeHeartbeatResponse response =
                heartbeatService.acceptHeartbeat(
                        nodeId,
                        rawCredential,
                        request
                );

        return ResponseEntity
                .ok()
                .cacheControl(CacheControl.noStore())
                .body(response);
    }
}
