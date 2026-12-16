package com.cloudforge.controlplane.gateway.controller;

import com.cloudforge.controlplane.gateway.dto.GatewayRoutesResponse;
import com.cloudforge.controlplane.gateway.service.GatewayRouteQueryService;

import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Read API of the gateway.
 *
 * GatewayAccessConfiguration requires the gateway token for every
 * path of this controller.
 */
@RestController
@RequestMapping(
        value = "/api/v1/gateway",
        produces = MediaType.APPLICATION_JSON_VALUE
)
public class GatewayRouteController {

    private final GatewayRouteQueryService routes;

    public GatewayRouteController(GatewayRouteQueryService routes) {
        this.routes = routes;
    }

    @GetMapping("/routes")
    public ResponseEntity<GatewayRoutesResponse> routes() {
        return ResponseEntity
                .ok()
                .cacheControl(CacheControl.noStore())
                .body(routes.routes());
    }
}
