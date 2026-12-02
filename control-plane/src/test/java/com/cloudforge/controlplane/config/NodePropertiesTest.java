
package com.cloudforge.controlplane.config;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;

class NodePropertiesTest {

    private static ValidatorFactory validatorFactory;

    private static Validator validator;


    @BeforeAll
    static void setUp() {

        validatorFactory =
                Validation.buildDefaultValidatorFactory();

        validator = validatorFactory.getValidator();
    }


    @AfterAll
    static void tearDown() {

        if (validatorFactory != null) {

            validatorFactory.close();
        }
    }


    @Test
    void shouldAcceptDefaultConfiguration() {

        var properties = new NodeProperties(
                10,
                30,
                60, 60
        );

        assertTrue(
                validator.validate(properties).isEmpty()
        );

        assertTrue(
                properties.isTimeoutRangeValid()
        );
    }


    @Test
    void shouldAcceptCustomConfiguration() {

        var properties = new NodeProperties(
                5,
                20,
                45, 60
        );

        assertTrue(
                validator.validate(properties).isEmpty()
        );
    }


    @ParameterizedTest
    @CsvSource({
            "0,30,60",
            "-1,30,60",
            "10,0,60",
            "10,-1,60",
            "10,30,0",
            "10,30,-1"
    })
    void shouldRejectNonPositiveValues(
            int heartbeat,
            int suspect,
            int unreachable
    ) {

        var properties = new NodeProperties(
                heartbeat,
                suspect,
                unreachable, 60
        );

        assertFalse(
                validator.validate(properties).isEmpty()
        );
    }


    @ParameterizedTest
    @CsvSource({
            "30,30,60",
            "40,30,60",
            "10,60,60",
            "10,70,60",
            "30,20,10"
    })
    void shouldRejectInvalidTimeoutOrdering(
            int heartbeat,
            int suspect,
            int unreachable
    ) {

        var properties = new NodeProperties(
                heartbeat,
                suspect,
                unreachable, 60
        );

        assertFalse(
                properties.isTimeoutRangeValid()
        );

        assertFalse(
                validator.validate(properties).isEmpty()
        );
    }


    @Test
    void shouldConvertHeartbeatIntervalToDuration() {

        var properties = new NodeProperties(
                10,
                30,
                60, 60
        );

        assertEquals(
                Duration.ofSeconds(10),
                properties.heartbeatInterval()
        );
    }


    @Test
    void shouldConvertSuspectTimeoutToDuration() {

        var properties = new NodeProperties(
                10,
                30,
                60, 60
        );

        assertEquals(
                Duration.ofSeconds(30),
                properties.suspectTimeout()
        );
    }


    @Test
    void shouldConvertUnreachableTimeoutToDuration() {

        var properties = new NodeProperties(
                10,
                30,
                60, 60
        );

        assertEquals(
                Duration.ofSeconds(60),
                properties.unreachableTimeout()
        );
    }


    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(NodeProperties.class)
    static class TestConfiguration {
    }


    private final ApplicationContextRunner contextRunner =
            new ApplicationContextRunner()
                    .withUserConfiguration(
                            TestConfiguration.class
                    );


    @Test
    void shouldBindValidSpringConfiguration() {

        contextRunner
                .withPropertyValues(
                        "cloudforge.node.heartbeat-interval-seconds=10",
                        "cloudforge.node.suspect-timeout-seconds=30",
                        "cloudforge.node.unreachable-timeout-seconds=60",
                        "cloudforge.node.metrics-sample-interval-seconds=60"
                )
                .run(context -> {

                    assertNull(
                            context.getStartupFailure()
                    );

                    var properties = context.getBean(
                            NodeProperties.class
                    );

                    assertEquals(
                            10,
                            properties.heartbeatIntervalSeconds()
                    );

                    assertEquals(
                            30,
                            properties.suspectTimeoutSeconds()
                    );

                    assertEquals(
                            60,
                            properties.unreachableTimeoutSeconds()
                    );
                });
    }


    @Test
    void shouldRejectInvalidSpringConfiguration() {

        contextRunner
                .withPropertyValues(
                        "cloudforge.node.heartbeat-interval-seconds=40",
                        "cloudforge.node.suspect-timeout-seconds=30",
                        "cloudforge.node.unreachable-timeout-seconds=60"
                )
                .run(context -> {

                    assertNotNull(
                            context.getStartupFailure()
                    );
                });
    }


@Test
void shouldConvertMetricSamplingIntervalToDuration() {

    var properties = new NodeProperties(10, 30, 60, 120);

    assertEquals(
            java.time.Duration.ofSeconds(120),
            properties.metricsSampleInterval()
    );
}

@ParameterizedTest
@ValueSource(ints = {0, -1})
void shouldRejectNonPositiveMetricSamplingInterval(int interval) {

    var properties = new NodeProperties(10, 30, 60, interval);

    try (var factory =
            jakarta.validation.Validation
                    .buildDefaultValidatorFactory()) {

        var violations = factory.getValidator()
                .validate(properties);

        assertTrue(
                violations.stream().anyMatch(
                        violation -> violation.getPropertyPath()
                                .toString()
                                .equals("metricsSampleIntervalSeconds")
                )
        );
    }
}

@Test
void shouldRejectInvalidMetricSamplingConfiguration() {

    contextRunner
            .withPropertyValues(
                    "cloudforge.node.heartbeat-interval-seconds=10",
                    "cloudforge.node.suspect-timeout-seconds=30",
                    "cloudforge.node.unreachable-timeout-seconds=60",
                    "cloudforge.node.metrics-sample-interval-seconds=0"
            )
            .run(context -> {
                assertNotNull(context.getStartupFailure());
            });
}

}
