
package com.cloudforge.controlplane.config;

import com.cloudforge.controlplane.auth.dto.IssuedEnrollmentToken;
import com.cloudforge.controlplane.auth.exception.EnrollmentTokenException;
import com.cloudforge.controlplane.auth.exception.EnrollmentTokenException.Reason;
import com.cloudforge.controlplane.auth.service.EnrollmentTokenService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies actual Spring Boot security configuration
 * binding and its integration with production services.
 *
 * Database changes are rolled back after each test.
 */
@SpringBootTest
@ActiveProfiles("test")
@Transactional
class SecurityConfigurationIntegrationTest {

    @Autowired
    private ApplicationContext applicationContext;

    @Autowired
    private Environment environment;

    @Autowired
    private SecurityProperties securityProperties;

    @Autowired
    private EnrollmentTokenService enrollmentTokenService;

    @Autowired
    private Clock clock;

    @Autowired
    private JdbcTemplate jdbcTemplate;


    // ==========================================
    // Database safety verification
    // ==========================================

    @BeforeEach
    void verifyTestDatabase() {

        assertEquals(
                "cloudforge_test",

                jdbcTemplate.queryForObject(
                        "SELECT current_database()",
                        String.class
                )
        );
    }


    // ==========================================
    // Configuration bean verification
    // ==========================================

    @Test
    void shouldExposeSecurityPropertiesBean() {

        SecurityProperties resolved =
                applicationContext.getBean(
                        SecurityProperties.class
                );

        assertSame(
                securityProperties,
                resolved
        );

        assertNotNull(
                resolved.enrollment()
        );

        assertNotNull(
                resolved.credential()
        );
    }


    @Test
    void shouldBindEnrollmentConfiguration() {

        SecurityProperties.Enrollment enrollment =
                securityProperties.enrollment();

        Integer expectedDefault =
                environment.getRequiredProperty(
                        "cloudforge.security.enrollment.default-lifetime-minutes",
                        Integer.class
                );

        Integer expectedMinimum =
                environment.getRequiredProperty(
                        "cloudforge.security.enrollment.minimum-lifetime-minutes",
                        Integer.class
                );

        Integer expectedMaximum =
                environment.getRequiredProperty(
                        "cloudforge.security.enrollment.maximum-lifetime-minutes",
                        Integer.class
                );

        assertEquals(
                expectedDefault.intValue(),
                enrollment.defaultLifetimeMinutes()
        );

        assertEquals(
                expectedMinimum.intValue(),
                enrollment.minimumLifetimeMinutes()
        );

        assertEquals(
                expectedMaximum.intValue(),
                enrollment.maximumLifetimeMinutes()
        );

        assertTrue(
                enrollment.minimumLifetime()
                        .compareTo(
                                enrollment.defaultLifetime()
                        ) <= 0
        );

        assertTrue(
                enrollment.defaultLifetime()
                        .compareTo(
                                enrollment.maximumLifetime()
                        ) <= 0
        );

        assertEquals(
                Duration.ofMinutes(expectedDefault),
                enrollment.defaultLifetime()
        );
    }


    @Test
    void shouldBindCredentialConfiguration() {

        Integer expectedInterval =
                environment.getRequiredProperty(
                        "cloudforge.security.credential.usage-update-interval-seconds",
                        Integer.class
                );

        assertEquals(
                expectedInterval.intValue(),

                securityProperties.credential()
                        .usageUpdateIntervalSeconds()
        );

        assertEquals(
                Duration.ofSeconds(expectedInterval),

                securityProperties.credential()
                        .usageUpdateInterval()
        );

        assertTrue(expectedInterval > 0);
    }


    @Test
    void shouldUseUtcApplicationClock() {

        assertEquals(
                ZoneOffset.UTC,
                clock.getZone()
        );

        assertSame(
                clock,
                applicationContext.getBean(
                        Clock.class
                )
        );

        Instant before = Instant.now();

        Instant applicationTime =
                clock.instant();

        Instant after = Instant.now();

        assertFalse(
                applicationTime.isBefore(
                        before.minusSeconds(1)
                )
        );

        assertFalse(
                applicationTime.isAfter(
                        after.plusSeconds(1)
                )
        );
    }


    // ==========================================
    // Configuration-driven service behavior
    // ==========================================

    @Test
    void shouldIssueTokenUsingConfiguredDefault() {

        IssuedEnrollmentToken issued =
                enrollmentTokenService.issueToken(
                        "Configuration default test",
                        null
                );

        Duration actualLifetime =
                Duration.between(
                        issued.createdAt(),
                        issued.expiresAt()
                );

        assertEquals(
                securityProperties.enrollment()
                        .defaultLifetime(),

                actualLifetime
        );
    }


    @Test
    void shouldAcceptConfiguredMinimumLifetime() {

        Duration minimum =
                securityProperties.enrollment()
                        .minimumLifetime();

        IssuedEnrollmentToken issued =
                enrollmentTokenService.issueToken(
                        "Configuration minimum test",
                        minimum
                );

        assertEquals(
                minimum,

                Duration.between(
                        issued.createdAt(),
                        issued.expiresAt()
                )
        );
    }


    @Test
    void shouldAcceptConfiguredMaximumLifetime() {

        Duration maximum =
                securityProperties.enrollment()
                        .maximumLifetime();

        IssuedEnrollmentToken issued =
                enrollmentTokenService.issueToken(
                        "Configuration maximum test",
                        maximum
                );

        assertEquals(
                maximum,

                Duration.between(
                        issued.createdAt(),
                        issued.expiresAt()
                )
        );
    }


    @Test
    void shouldRejectLifetimeAboveConfiguredMaximum() {

        Duration invalidLifetime =
                securityProperties.enrollment()
                        .maximumLifetime()
                        .plusNanos(1);

        EnrollmentTokenException exception =
                assertThrows(
                        EnrollmentTokenException.class,

                        () -> enrollmentTokenService.issueToken(
                                "Configuration rejection test",
                                invalidLifetime
                        )
                );

        assertEquals(
                Reason.INVALID_LIFETIME,
                exception.getReason()
        );
    }
}
