package com.cloudforge.controlplane.gateway.service;

import com.cloudforge.controlplane.gateway.dto.GatewayBackendRow;
import com.cloudforge.controlplane.gateway.dto.GatewayRoutesResponse;
import com.cloudforge.controlplane.gateway.repository.GatewayRouteRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;

/**
 * Reads the routes of the gateway.
 */
@Service
public class GatewayRouteQueryService {

    private final GatewayRouteRepository routes;

    private final Clock clock;

    public GatewayRouteQueryService(
            GatewayRouteRepository routes,
            Clock clock
    ) {
        this.routes = routes;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public GatewayRoutesResponse routes() {

        List<GatewayRoutesResponse.Route> result = new ArrayList<>();

        String project = null;
        String application = null;
        List<GatewayRoutesResponse.Backend> backends = null;

        // Rows arrive ordered by project, application and age.
        for (GatewayBackendRow row : routes.findRoutableBackends()) {

            if (!row.project().equals(project)
                    || !row.application().equals(application)) {

                project = row.project();
                application = row.application();
                backends = new ArrayList<>();
                result.add(new GatewayRoutesResponse.Route(
                        project, application, backends
                ));
            }

            backends.add(new GatewayRoutesResponse.Backend(
                    row.deploymentId(),
                    row.hostPort(),
                    row.createdAt()
            ));
        }

        return new GatewayRoutesResponse(
                clock.instant(),
                result.stream()
                        .map(route -> new GatewayRoutesResponse.Route(
                                route.project(),
                                route.application(),
                                List.copyOf(route.backends())
                        ))
                        .toList()
        );
    }
}
