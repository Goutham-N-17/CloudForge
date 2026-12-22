package com.cloudforge.controlplane.provisioning.server;

import com.cloudforge.controlplane.config.ProvisioningProperties;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.jdbc.DataSourceProperties;
import org.springframework.stereotype.Component;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Refuses to start with settings of the managed server that are
 * incomplete or name the server of the platform database.
 *
 * PostgresManagedServer also compares the identity of both
 * servers, which detects one server behind two addresses.
 */
@Component
@ConditionalOnProperty(
        prefix = "cloudforge.provisioning",
        name = "enabled",
        havingValue = "true"
)
public class ManagedServerSettingsCheck {

    private static final Pattern HOST =
            Pattern.compile("[A-Za-z0-9]([A-Za-z0-9.-]*[A-Za-z0-9])?");

    private static final Pattern NAME =
            Pattern.compile("[a-z_][a-z0-9_]{0,62}");

    private static final Pattern PLATFORM_URL = Pattern.compile(
            "jdbc:postgresql://([^:/,]+)(?::(\\d{1,5}))?/.*"
    );

    public ManagedServerSettingsCheck(
            ProvisioningProperties properties,
            DataSourceProperties platform
    ) {
        check(properties.server(), platform.determineUrl());
    }

    static void check(
            ProvisioningProperties.Server server,
            String platformUrl
    ) {
        require(HOST.matcher(server.host()).matches(), "host");
        require(NAME.matcher(server.database()).matches(), "database");
        require(NAME.matcher(server.username()).matches(), "username");
        require(!server.password().isBlank(), "password");

        Matcher platform = PLATFORM_URL.matcher(platformUrl);

        // An address that cannot be read cannot be compared.
        if (!platform.matches()) {
            throw new IllegalStateException(
                    "The address of the platform database cannot be"
                            + " compared with the managed server"
            );
        }

        int platformPort = platform.group(2) == null
                ? 5432
                : Integer.parseInt(platform.group(2));

        if (server.port() == platformPort
                && sameHost(server.host(), platform.group(1))) {
            throw new IllegalStateException(
                    "cloudforge.provisioning.server names the server"
                            + " of the platform database"
            );
        }
    }

    private static boolean sameHost(String first, String second) {

        if (first.equalsIgnoreCase(second)) {
            return true;
        }

        try {
            List<InetAddress> addresses =
                    List.of(InetAddress.getAllByName(first));

            for (InetAddress address
                    : InetAddress.getAllByName(second)) {
                if (addresses.contains(address)) {
                    return true;
                }
            }

            return false;
        } catch (UnknownHostException exception) {
            // Compared again by identity before any change.
            return false;
        }
    }

    private static void require(boolean valid, String name) {
        if (!valid) {
            throw new IllegalStateException(
                    "cloudforge.provisioning.server." + name
                            + " is missing or not valid"
            );
        }
    }
}
