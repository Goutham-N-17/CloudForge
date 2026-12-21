package com.cloudforge.broker.http;

import com.cloudforge.broker.model.ResourceName;

import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.Semaphore;

/**
 * The part of the request permits that fetches may use.
 *
 * <p>A consumer that reads its answer slowly keeps the fetch, and so
 * a request permit, until the answer is written. All fetches together
 * therefore use at most half of the permits, and those of one client
 * at most half of that. Slow consumers leave the other permits to
 * appends and commits, and one client leaves fetches to the others.
 * Every share is at least one.
 *
 * <p>The clients are the configured ones, so their number is bounded.
 */
final class FetchShares {

    private final int all;
    private final int perClient;
    private final Semaphore free;
    private final ConcurrentMap<ResourceName, Semaphore> freePerClient = new ConcurrentHashMap<>();

    FetchShares(int maxConcurrentRequests) {

        if (maxConcurrentRequests < 1) {
            throw new IllegalArgumentException("At least one concurrent request is required");
        }

        this.all = Math.max(1, maxConcurrentRequests / 2);
        this.perClient = Math.max(1, all / 2);
        this.free = new Semaphore(all);
    }

    /** Most fetches at once. */
    int all() {
        return all;
    }

    /** Most fetches of one client at once. */
    int perClient() {
        return perClient;
    }

    /** Takes a place for one fetch of the client, or none; it never waits. */
    boolean tryAcquire(ResourceName client) {

        Semaphore ofClient = ofClient(client);

        if (!ofClient.tryAcquire()) {
            return false;
        }

        if (!free.tryAcquire()) {
            ofClient.release();
            return false;
        }

        return true;
    }

    /** Returns the place taken for one fetch of the client. */
    void release(ResourceName client) {
        free.release();
        ofClient(client).release();
    }

    private Semaphore ofClient(ResourceName client) {
        Objects.requireNonNull(client, "Client is required");
        return freePerClient.computeIfAbsent(client, name -> new Semaphore(perClient));
    }
}
