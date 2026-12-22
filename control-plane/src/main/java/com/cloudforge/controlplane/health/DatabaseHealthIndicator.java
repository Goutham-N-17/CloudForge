package com.cloudforge.controlplane.health;

import java.sql.Connection;
import java.sql.SQLException;

import javax.sql.DataSource;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.stereotype.Component;

/**
 * Platform database check of the readiness probe. It replaces the default
 * check, whose validation has no time limit and can hang while the database
 * accepts connections but does not answer. Borrowing is limited by the pool's
 * timeouts and validation by {@link #VALIDATION_TIMEOUT_SECONDS}.
 */
@Component("dbHealthIndicator")
public class DatabaseHealthIndicator implements HealthIndicator {

    static final int VALIDATION_TIMEOUT_SECONDS = 2;

    private static final Logger LOGGER = LoggerFactory.getLogger(
        DatabaseHealthIndicator.class
    );

    private final DataSource dataSource;

    public DatabaseHealthIndicator(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    @Override
    public Health health() {
        try (Connection connection = dataSource.getConnection()) {
            if (connection.isValid(VALIDATION_TIMEOUT_SECONDS)) {
                return Health.up().build();
            }
            LOGGER.warn("Platform database did not answer within {} s",
                VALIDATION_TIMEOUT_SECONDS);
        } catch (SQLException | RuntimeException exception) {
            LOGGER.warn("Platform database check failed: {}",
                exception.getClass().getSimpleName());
        }
        return Health.down().build();
    }
}
