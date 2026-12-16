package com.cloudforge.gateway.backend;

/**
 * Supplies the complete current route table.
 */
@FunctionalInterface
public interface RouteSource {

    RouteTable fetch() throws RouteFetchException, InterruptedException;
}
