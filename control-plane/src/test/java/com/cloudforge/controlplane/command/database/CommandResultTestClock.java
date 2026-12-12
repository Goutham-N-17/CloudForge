package com.cloudforge.controlplane.command.database;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Thread-safe, controllable clock for command result
 * integration and concurrency tests.
 *
 * Time advances only when explicitly requested by a test.
 */
public final class CommandResultTestClock extends Clock {

    private final AtomicReference<Instant> currentTime;

    private final ZoneId zone;

    public CommandResultTestClock(Instant initialTime) {

        this(
                new AtomicReference<>(
                        Objects.requireNonNull(initialTime)
                ),
                ZoneOffset.UTC
        );
    }

    private CommandResultTestClock(
            AtomicReference<Instant> currentTime,
            ZoneId zone
    ) {

        this.currentTime =
                Objects.requireNonNull(currentTime);

        this.zone =
                Objects.requireNonNull(zone);
    }

    @Override
    public ZoneId getZone() {

        return zone;
    }

    @Override
    public Clock withZone(ZoneId requestedZone) {

        Objects.requireNonNull(requestedZone);

        if (zone.equals(requestedZone)) {

            return this;
        }

        return new CommandResultTestClock(
                currentTime,
                requestedZone
        );
    }

    @Override
    public Instant instant() {

        return currentTime.get();
    }

    public void setTime(Instant time) {

        currentTime.set(
                Objects.requireNonNull(time)
        );
    }

    public Instant advance(Duration duration) {

        Objects.requireNonNull(duration);

        if (duration.isNegative()) {

            throw new IllegalArgumentException(
                    "Clock advancement cannot be negative"
            );
        }

        return currentTime.updateAndGet(
                previous -> previous.plus(duration)
        );
    }

    public void resetToCurrentTime() {

        setTime(
                Instant.now()
                        .truncatedTo(ChronoUnit.MICROS)
        );
    }

    // ========================================================
    // Spring integration test configuration
    // ========================================================

    @TestConfiguration(proxyBeanMethods = false)
    public static class TestClockConfiguration {

        @Bean
        @Primary
        public CommandResultTestClock commandResultTestClock() {

            return new CommandResultTestClock(
                    Instant.now()
                            .truncatedTo(ChronoUnit.MICROS)
            );
        }
    }
}