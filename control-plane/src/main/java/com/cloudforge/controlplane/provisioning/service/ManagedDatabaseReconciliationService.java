package com.cloudforge.controlplane.provisioning.service;

import com.cloudforge.controlplane.config.ProvisioningProperties;
import com.cloudforge.controlplane.provisioning.domain.ManagedDatabaseStatus;
import com.cloudforge.controlplane.provisioning.dto.ManagedReconciliationResponse;
import com.cloudforge.controlplane.provisioning.dto.ManagedReconciliationResponse.Failed;
import com.cloudforge.controlplane.provisioning.dto.ManagedReconciliationResponse.Missing;
import com.cloudforge.controlplane.provisioning.entity.ManagedDatabase;
import com.cloudforge.controlplane.provisioning.exception.ProvisioningException;
import com.cloudforge.controlplane.provisioning.repository.ManagedDatabaseRepository;
import com.cloudforge.controlplane.provisioning.server.ManagedInventory;
import com.cloudforge.controlplane.provisioning.server.ManagedServer;
import com.cloudforge.controlplane.provisioning.server.ManagedServerException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Compares the managed databases with what exists on the managed
 * server and reports the differences.
 *
 * It never creates, changes or drops anything: an object that the
 * report names is left for an operator, and pending work is left
 * for the worker. A report taken while the worker deletes can name
 * the objects of that deletion once.
 */
@Service
public class ManagedDatabaseReconciliationService {

    private static final Logger log = LoggerFactory.getLogger(
            ManagedDatabaseReconciliationService.class
    );

    private static final Pattern GENERATED =
            Pattern.compile("cf(?:db|role)_([0-9a-f]{32})");

    private final ProvisioningProperties properties;

    private final ManagedDatabaseRepository databases;

    private final ManagedServer server;

    private final TransactionTemplate transactions;

    private final Clock clock;

    public ManagedDatabaseReconciliationService(
            ProvisioningProperties properties,
            ManagedDatabaseRepository databases,
            ManagedServer server,
            TransactionTemplate transactions,
            Clock clock
    ) {
        this.properties = properties;
        this.databases = databases;
        this.server = server;
        this.transactions = transactions;
        this.clock = clock;
    }

    public ManagedReconciliationResponse report() {

        if (!properties.enabled()) {
            throw new ProvisioningException(
                    ProvisioningException.Reason.PROVISIONING_DISABLED
            );
        }

        ManagedInventory inventory;

        try {
            inventory = server.inventory();
        } catch (ManagedServerException exception) {
            log.warn(
                    "Managed databases were not reconciled: {}",
                    exception.getMessage()
            );
            throw new ProvisioningException(
                    ManagedDatabaseCredentialService.reasonOf(
                            exception.getReason()
                    )
            );
        }

        // Read after the server, so a database requested meanwhile
        // is pending rather than missing.
        return transactions.execute(status -> compare(
                inventory,
                databases.findAllWithProject()
        ));
    }

    private ManagedReconciliationResponse compare(
            ManagedInventory inventory,
            List<ManagedDatabase> rows
    ) {
        Map<UUID, ManagedDatabase> byId = new HashMap<>();
        long pending = 0;
        List<Failed> failed = new ArrayList<>();
        List<Missing> missing = new ArrayList<>();

        for (ManagedDatabase row : rows) {

            byId.put(row.getId(), row);

            if (row.getStatus().isPending()) {
                pending++;
            } else if (row.getStatus() == ManagedDatabaseStatus.FAILED) {
                failed.add(new Failed(
                        row.getId(),
                        row.getProject().getName(),
                        row.getName(),
                        row.getErrorCode()
                ));
            } else if (row.getStatus() == ManagedDatabaseStatus.READY) {
                List<String> gone = new ArrayList<>();
                if (!inventory.databases().containsKey(row.getDatabaseName())) {
                    gone.add("database");
                }
                if (!inventory.roles().containsKey(row.getRoleName())) {
                    gone.add("role");
                }
                if (!gone.isEmpty()) {
                    missing.add(new Missing(
                            row.getId(),
                            row.getProject().getName(),
                            row.getName(),
                            gone
                    ));
                }
            }
        }

        List<String> orphaned = new ArrayList<>();
        List<String> unmarked = new ArrayList<>();

        Map<String, String> objects = new HashMap<>(inventory.roles());
        objects.putAll(inventory.databases());

        objects.forEach((name, comment) -> {

            Matcher generated = GENERATED.matcher(name);

            if (!generated.matches()) {
                return;
            }

            UUID id = uuid(generated.group(1));
            ManagedDatabase row = byId.get(id);

            if (!("cloudforge:managed-database:" + id).equals(comment)) {
                // An interrupted creation is finished or removed by
                // the worker; anything else is left alone.
                if (row == null || !row.getStatus().isPending()) {
                    unmarked.add(name);
                }
            } else if (row == null
                    || row.getStatus() == ManagedDatabaseStatus.DELETED) {
                orphaned.add(name);
            }
        });

        orphaned.sort(Comparator.naturalOrder());
        unmarked.sort(Comparator.naturalOrder());
        failed.sort(Comparator.comparing(Failed::databaseId));
        missing.sort(Comparator.comparing(Missing::databaseId));

        return new ManagedReconciliationResponse(
                clock.instant().truncatedTo(ChronoUnit.MICROS),
                pending,
                failed,
                missing,
                orphaned,
                unmarked
        );
    }

    private static UUID uuid(String hex) {
        return UUID.fromString(hex.replaceFirst(
                "(.{8})(.{4})(.{4})(.{4})(.{12})",
                "$1-$2-$3-$4-$5"
        ));
    }
}
