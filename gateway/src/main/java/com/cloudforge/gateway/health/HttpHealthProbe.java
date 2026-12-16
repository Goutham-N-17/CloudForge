package com.cloudforge.gateway.health;

import com.cloudforge.gateway.backend.Backend;

import java.io.IOException;
import java.io.InputStream;
import java.net.ProxySelector;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Objects;

/**
 * Probes a backend with an HTTP GET of its root path.
 *
 * <p>Any answer below 500 counts as a success: the workload is
 * running and answering, even if its root path is not a page. A
 * server error, a refused or reset connection and a missing answer
 * within the timeout count as failures. The body is never read.
 */
public final class HttpHealthProbe implements HealthProbe, AutoCloseable {

    public static final String PATH = "/";

    private final HttpClient client;
    private final Duration timeout;

    public HttpHealthProbe(Duration timeout) {

        this.timeout = Objects.requireNonNull(timeout, "Probe timeout is required");
        this.client = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .followRedirects(HttpClient.Redirect.NEVER)
                .proxy(HttpClient.Builder.NO_PROXY)
                .connectTimeout(timeout)
                .build();
    }

    @Override
    public boolean check(Backend backend) {

        HttpRequest request = HttpRequest.newBuilder(URI.create("http://" + backend.authority() + PATH))
                .timeout(timeout)
                .header("User-Agent", "cloudforge-gateway-health")
                .GET()
                .build();

        try {
            HttpResponse<InputStream> response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
            response.body().close();
            return response.statusCode() < 500;
        } catch (IOException exception) {
            return false;
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    @Override
    public void close() {
        client.shutdownNow();
    }
}
