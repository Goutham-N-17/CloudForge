package com.cloudforge.controlplane.monitoring.service;

import com.cloudforge.common.enums.CommandStatus;
import com.cloudforge.common.enums.NodeStatus;
import com.cloudforge.common.enums.WorkloadState;
import com.cloudforge.controlplane.config.StorageProperties;
import com.cloudforge.controlplane.provisioning.domain.ManagedDatabaseStatus;
import com.cloudforge.controlplane.workload.domain.DesiredWorkloadState;

import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.Tag;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.sql.ResultSet;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class OperationalStateSamplerTest {

    private static final Instant NOW = Instant.parse("2026-12-22T10:00:00Z");

    private JdbcTemplate jdbc;

    private SimpleMeterRegistry registry;

    private OperationalStateSampler sampler;

    /** Rows that the next queries return, by table. */
    private final Map<String, List<String[]>> rows = new HashMap<>();

    private long reserved;

    @BeforeEach
    void setUp() {

        jdbc = mock(JdbcTemplate.class);
        registry = new SimpleMeterRegistry();

        PlatformTransactionManager transactions =
                mock(PlatformTransactionManager.class);
        when(transactions.getTransaction(any()))
                .thenReturn(new SimpleTransactionStatus());

        when(jdbc.query(anyString(), anyRowMapper()))
                .thenAnswer(invocation -> answer(
                        invocation.getArgument(0),
                        invocation.getArgument(1)
                ));
        when(jdbc.queryForObject(anyString(), eq(Long.class)))
                .thenAnswer(invocation -> reserved);

        sampler = new OperationalStateSampler(
                jdbc,
                transactions,
                Clock.fixed(NOW, ZoneOffset.UTC),
                new StorageProperties(1_073_741_824L, 60_000),
                registry
        );
    }

    @Test
    void shouldRegisterEveryStateAsNoDataBeforeTheFirstSample() {

        int workloads = DesiredWorkloadState.values().length
                * (WorkloadState.values().length + 1);

        assertThat(gauges(OperationalStateSampler.NODES))
                .isEqualTo(NodeStatus.values().length);
        assertThat(gauges(OperationalStateSampler.COMMANDS))
                .isEqualTo(CommandStatus.values().length);
        assertThat(gauges(OperationalStateSampler.WORKLOADS))
                .isEqualTo(workloads);
        assertThat(gauges(OperationalStateSampler.MANAGED_DATABASES))
                .isEqualTo(ManagedDatabaseStatus.values().length);

        assertThat(registry.getMeters())
                .filteredOn(meter -> meter.getId().getType()
                        == Meter.Type.GAUGE)
                .allSatisfy(meter -> assertThat(
                        registry.get(meter.getId().getName())
                                .tags(meter.getId().getTags())
                                .gauge()
                                .value()).isNaN());

        for (Meter meter : registry.getMeters()) {
            for (Tag tag : meter.getId().getTags()) {
                assertThat(tag.getValue()).matches("[a-z_]+");
            }
        }
    }

    @Test
    void shouldReportCountsAndZeroForStatesWithoutRows() {

        rows.put("nodes", List.<String[]>of(
                new String[] {"READY", null, "3"},
                new String[] {"SUSPECT", null, "1"}
        ));
        rows.put("workloads", List.<String[]>of(
                new String[] {"RUNNING", "none", "2"},
                new String[] {"STOPPED", "EXITED", "1"}
        ));
        rows.put("managed_databases", List.<String[]>of(
                new String[] {"READY", null, "4"}
        ));
        reserved = 201_326_592L;

        assertThat(sampler.sampleOnce()).isTrue();

        assertThat(gauge(OperationalStateSampler.NODES, "status", "ready"))
                .isEqualTo(3.0);
        assertThat(gauge(OperationalStateSampler.NODES, "status",
                "suspect")).isEqualTo(1.0);
        assertThat(gauge(OperationalStateSampler.NODES, "status",
                "removed")).isZero();
        assertThat(gauge(OperationalStateSampler.COMMANDS, "status",
                "pending")).isZero();
        assertThat(registry.get(OperationalStateSampler.WORKLOADS)
                .tag("desired", "running")
                .tag("observed", "none")
                .gauge()
                .value()).isEqualTo(2.0);
        assertThat(registry.get(OperationalStateSampler.WORKLOADS)
                .tag("desired", "stopped")
                .tag("observed", "exited")
                .gauge()
                .value()).isEqualTo(1.0);
        assertThat(gauge(OperationalStateSampler.MANAGED_DATABASES,
                "status", "ready")).isEqualTo(4.0);
        assertThat(scalar(OperationalStateSampler.STORAGE_CAPACITY))
                .isEqualTo(1_073_741_824.0);
        assertThat(scalar(OperationalStateSampler.STORAGE_RESERVED))
                .isEqualTo(201_326_592.0);
        assertThat(scalar(OperationalStateSampler.SAMPLED_AT))
                .isEqualTo((double) NOW.getEpochSecond());
        assertThat(samples("succeeded")).isEqualTo(1.0);
    }

    @Test
    void shouldIgnoreValuesOutsideTheKnownStates() {

        rows.put("nodes", List.<String[]>of(
                new String[] {"READY", null, "2"},
                new String[] {"SOMETHING_ELSE", null, "5"}
        ));

        assertThat(sampler.sampleOnce()).isTrue();

        assertThat(gauges(OperationalStateSampler.NODES))
                .isEqualTo(NodeStatus.values().length);
        assertThat(gauge(OperationalStateSampler.NODES, "status", "ready"))
                .isEqualTo(2.0);
    }

    @Test
    void shouldKeepTheLastValuesWhenTheDatabaseCannotBeRead() {

        rows.put("nodes", List.<String[]>of(
                new String[] {"READY", null, "2"}
        ));
        assertThat(sampler.sampleOnce()).isTrue();

        doThrow(new DataAccessResourceFailureException(
                "database unavailable"
        )).when(jdbc).query(anyString(), anyRowMapper());

        assertThat(sampler.sampleOnce()).isFalse();
        assertThat(sampler.sampleOnce()).isFalse();

        assertThat(gauge(OperationalStateSampler.NODES, "status", "ready"))
                .isEqualTo(2.0);
        assertThat(scalar(OperationalStateSampler.SAMPLED_AT))
                .isEqualTo((double) NOW.getEpochSecond());
        assertThat(samples("succeeded")).isEqualTo(1.0);
        assertThat(samples("failed")).isEqualTo(2.0);
    }

    @Test
    void shouldReportNoDataUntilAFirstSampleSucceeds() {

        doThrow(new DataAccessResourceFailureException(
                "database unavailable"
        )).when(jdbc).query(anyString(), anyRowMapper());

        assertThat(sampler.sampleOnce()).isFalse();

        assertThat(gauge(OperationalStateSampler.NODES, "status", "ready"))
                .isNaN();
        assertThat(scalar(OperationalStateSampler.SAMPLED_AT)).isNaN();
    }

    /**
     * Matches any row mapper of JdbcTemplate.query(String, RowMapper),
     * typed, so that the stubbing needs no unchecked conversion.
     */
    private static RowMapper<Object> anyRowMapper() {
        return any();
    }

    private List<Object> answer(String sql, RowMapper<?> mapper)
            throws Exception {

        String table = sql.replaceAll("(?s).* FROM ([a-z_]+).*", "$1");
        List<Object> mapped = new ArrayList<>();
        int index = 0;

        for (String[] row : rows.getOrDefault(table, List.of())) {
            ResultSet resultSet = mock(ResultSet.class);
            when(resultSet.getString(1)).thenReturn(row[0]);
            when(resultSet.getString(2)).thenReturn(row[1]);
            when(resultSet.getLong(3)).thenReturn(Long.parseLong(row[2]));
            mapped.add(mapper.mapRow(resultSet, index++));
        }

        return mapped;
    }

    private double gauge(String name, String key, String value) {
        return registry.get(name).tag(key, value).gauge().value();
    }

    private double scalar(String name) {
        return registry.get(name).gauge().value();
    }

    private double samples(String outcome) {
        return registry.get(OperationalStateSampler.SAMPLES)
                .tag("outcome", outcome)
                .counter()
                .count();
    }

    private long gauges(String name) {
        return registry.getMeters().stream()
                .filter(meter -> meter.getId().getName().equals(name))
                .count();
    }
}
