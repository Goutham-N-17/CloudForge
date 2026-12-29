package com.cloudforge.controlplane.node.controller;

import com.cloudforge.common.enums.NodeStatus;
import com.cloudforge.controlplane.node.dto.NodeMetricSeriesResponse;
import com.cloudforge.controlplane.node.dto.NodePageResponse;
import com.cloudforge.controlplane.node.dto.NodeQueryResponse;
import com.cloudforge.controlplane.node.service.NodeMetricQueryService;
import com.cloudforge.controlplane.node.service.NodeQueryService;

import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Administrative node queries of ADR-055, for the operator token
 * only (OperatorAccessConfiguration).
 */
@RestController
@RequestMapping(
        value = "/api/v1/nodes",
        produces = MediaType.APPLICATION_JSON_VALUE
)
public class NodeQueryController {

    private final NodeQueryService nodes;
    private final NodeMetricQueryService metrics;

    public NodeQueryController(
            NodeQueryService nodes,
            NodeMetricQueryService metrics
    ) {
        this.nodes = nodes;
        this.metrics = metrics;
    }

    /**
     * Nodes other than REMOVED, newest first, or the nodes of one
     * status.
     */
    @GetMapping
    public ResponseEntity<NodePageResponse> list(
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "20") int size,
            @RequestParam(name = "status", required = false)
            NodeStatus status
    ) {
        return ok(nodes.listNodes(page, size, status));
    }

    @GetMapping("/{nodeId}")
    public ResponseEntity<NodeQueryResponse> get(
            @PathVariable("nodeId") UUID nodeId
    ) {
        return ok(nodes.getNode(nodeId));
    }

    @GetMapping("/{nodeId}/metrics")
    public ResponseEntity<NodeMetricSeriesResponse> metrics(
            @PathVariable("nodeId") UUID nodeId,
            @RequestParam(name = "minutes", defaultValue = "60")
            int minutes,
            @RequestParam(name = "limit", defaultValue = "1000")
            int limit
    ) {
        return ok(metrics.series(nodeId, minutes, limit));
    }

    private static <T> ResponseEntity<T> ok(T body) {
        return ResponseEntity
                .ok()
                .cacheControl(CacheControl.noStore())
                .body(body);
    }
}
