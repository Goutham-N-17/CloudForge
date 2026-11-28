package com.cloudforge.controlplane.database;

import com.cloudforge.controlplane.node.entity.Node;
import com.cloudforge.controlplane.node.entity.NodeMetric;
import com.cloudforge.controlplane.auth.entity.EnrollmentToken;
import com.cloudforge.controlplane.auth.entity.NodeCredential;

import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.metamodel.EntityType;

import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
class DatabaseSchemaTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    // ========================================================
    // A. Expected database tables
    // ========================================================

    private static final Set<String> EXPECTED_TABLES = Set.of(
            "nodes",
            "node_metrics",
            "enrollment_tokens",
            "node_credentials"
    );

    // ========================================================
    // B. Test database isolation
    // ========================================================

    @Test
    void shouldConnectToTestDatabase() {

        String database = jdbcTemplate.queryForObject(
                "SELECT current_database()",
                String.class
        );

        assertThat(database)
                .isEqualTo("cloudforge_test");
    }

    // ========================================================
    // C. Application table verification
    // ========================================================

    @Test
    void shouldContainAllCoreTables() {

        Set<String> actualTables = Set.copyOf(
                jdbcTemplate.queryForList(
                        """
                        SELECT table_name
                        FROM information_schema.tables
                        WHERE table_schema = 'public'
                          AND table_type = 'BASE TABLE'
                          AND table_name IN (
                              'nodes',
                              'node_metrics',
                              'enrollment_tokens',
                              'node_credentials'
                          )
                        """,
                        String.class
                )
        );

        assertThat(actualTables)
                .isEqualTo(EXPECTED_TABLES);
    }

    // ========================================================
    // D. Column verification
    // ========================================================

    @Test
    void shouldContainAllCoreColumns() {

        Map<String, Long> expectedCounts = Map.of(
                "nodes", 25L,
                "node_metrics", 13L,
                "enrollment_tokens", 8L,
                "node_credentials", 7L
        );

        Map<String, Long> actualCounts =
                jdbcTemplate.query(
                        """
                        SELECT table_name, COUNT(*) AS total
                        FROM information_schema.columns
                        WHERE table_schema = 'public'
                          AND table_name IN (
                              'nodes',
                              'node_metrics',
                              'enrollment_tokens',
                              'node_credentials'
                          )
                        GROUP BY table_name
                        """,
                        (rs, rowNum) -> Map.entry(
                                rs.getString("table_name"),
                                rs.getLong("total")
                        )
                )
                .stream()
                .collect(Collectors.toMap(
                        Map.Entry::getKey,
                        Map.Entry::getValue
                ));

        assertThat(actualCounts)
                .isEqualTo(expectedCounts);

        assertThat(
                actualCounts.values()
                        .stream()
                        .mapToLong(Long::longValue)
                        .sum()
        ).isEqualTo(53L);
    }

    // ========================================================
    // E. Constraint verification
    // ========================================================

    @Test
    void shouldContainAllNamedConstraints() {

        Map<String, Long> expectedCounts = Map.of(
                "nodes", 10L,
                "node_metrics", 10L,
                "enrollment_tokens", 10L,
                "node_credentials", 7L
        );

        Map<String, Long> actualCounts =
                jdbcTemplate.query(
                        """
                        SELECT
                            t.relname AS table_name,
                            COUNT(*) AS total
                        FROM pg_constraint c
                        JOIN pg_class t
                            ON c.conrelid = t.oid
                        JOIN pg_namespace n
                            ON t.relnamespace = n.oid
                        WHERE n.nspname = 'public'
                          AND t.relname IN (
                              'nodes',
                              'node_metrics',
                              'enrollment_tokens',
                              'node_credentials'
                          )
                        GROUP BY t.relname
                        """,
                        (rs, rowNum) -> Map.entry(
                                rs.getString("table_name"),
                                rs.getLong("total")
                        )
                )
                .stream()
                .collect(Collectors.toMap(
                        Map.Entry::getKey,
                        Map.Entry::getValue
                ));

        assertThat(actualCounts)
                .isEqualTo(expectedCounts);

        assertThat(
                actualCounts.values()
                        .stream()
                        .mapToLong(Long::longValue)
                        .sum()
        ).isEqualTo(37L);
    }

    // ========================================================
    // F. Index verification
    // ========================================================

    @Test
    void shouldContainAllApplicationIndexes() {

        Set<String> expectedIndexes = Set.of(
                "pk_nodes",
                "uq_nodes_node_name",
                "idx_nodes_status_heartbeat",

                "pk_node_metrics",
                "uq_node_metrics_heartbeat",
                "idx_node_metrics_node_sampled_at",
                "idx_node_metrics_sampled_at",

                "pk_enrollment_tokens",
                "uq_enrollment_tokens_hash",
                "uq_enrollment_tokens_consumed_node",
                "idx_enrollment_tokens_expiry",

                "pk_node_credentials",
                "uq_node_credentials_hash",
                "uq_node_credentials_active_node",
                "idx_node_credentials_node_created_at"
        );

        Set<String> actualIndexes = Set.copyOf(
                jdbcTemplate.queryForList(
                        """
                        SELECT indexname
                        FROM pg_indexes
                        WHERE schemaname = 'public'
                          AND tablename IN (
                              'nodes',
                              'node_metrics',
                              'enrollment_tokens',
                              'node_credentials'
                          )
                        """,
                        String.class
                )
        );

        assertThat(actualIndexes)
                .isEqualTo(expectedIndexes);

        assertThat(actualIndexes)
                .hasSize(15);
    }

    // ========================================================
    // G. Partial unique index verification
    // ========================================================

    @Test
    void shouldEnforceSingleActiveCredentialIndex() {

        String indexDefinition = jdbcTemplate.queryForObject(
                """
                SELECT indexdef
                FROM pg_indexes
                WHERE schemaname = 'public'
                  AND tablename = 'node_credentials'
                  AND indexname =
                      'uq_node_credentials_active_node'
                """,
                String.class
        );

        assertThat(indexDefinition)
                .isNotNull()
                .contains("CREATE UNIQUE INDEX")
                .contains("(node_id)")
                .contains("WHERE (revoked_at IS NULL)");
    }

    // ========================================================
    // H. Foreign key deletion policy
    // ========================================================

    @Test
    void shouldRestrictPhysicalNodeDeletion() {

        Set<String> expectedForeignKeys = Set.of(
                "fk_node_metrics_node",
                "fk_enrollment_tokens_node",
                "fk_node_credentials_node"
        );

        Set<String> actualForeignKeys = Set.copyOf(
                jdbcTemplate.queryForList(
                        """
                        SELECT c.conname
                        FROM pg_constraint c
                        JOIN pg_class t
                            ON c.conrelid = t.oid
                        JOIN pg_namespace n
                            ON t.relnamespace = n.oid
                        WHERE n.nspname = 'public'
                          AND t.relname IN (
                              'node_metrics',
                              'enrollment_tokens',
                              'node_credentials'
                          )
                          AND c.contype = 'f'
                          AND c.confdeltype = 'r'
                          AND c.confrelid =
                              'public.nodes'::regclass
                        """,
                        String.class
                )
        );

        assertThat(actualForeignKeys)
                .isEqualTo(expectedForeignKeys);
    }

    // ========================================================
    // I. Flyway migration verification
    // ========================================================

    @Test
    void shouldHaveSuccessfullyAppliedMigrationV1() {

        Map<String, Object> migration =
                jdbcTemplate.queryForMap(
                        """
                        SELECT
                            version,
                            script,
                            checksum,
                            success
                        FROM public.flyway_schema_history
                        WHERE version = '1'
                        """
                );

        assertThat(migration.get("version"))
                .isEqualTo("1");

        assertThat(migration.get("script"))
                .isEqualTo("V1__create_core_schema.sql");

        assertThat(migration.get("checksum"))
                .isEqualTo(-1550451169);

        assertThat(migration.get("success"))
                .isEqualTo(true);
    }

    // ========================================================
    // J. Hibernate entity discovery
    // ========================================================

    @Test
    void shouldManageAllCoreEntities() {

        Set<Class<?>> expectedEntities = Set.of(
                Node.class,
                NodeMetric.class,
                EnrollmentToken.class,
                NodeCredential.class
        );

        Set<Class<?>> actualEntities =
                entityManagerFactory
                        .getMetamodel()
                        .getEntities()
                        .stream()
                        .map(EntityType::getJavaType)
                        .collect(Collectors.toSet());

        assertThat(actualEntities)
                .containsAll(expectedEntities);
    }
}