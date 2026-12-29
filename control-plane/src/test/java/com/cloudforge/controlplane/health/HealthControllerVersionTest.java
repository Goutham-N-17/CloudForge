package com.cloudforge.controlplane.health;

import java.util.Properties;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.boot.info.BuildProperties;

import static org.assertj.core.api.Assertions.assertThat;

class HealthControllerVersionTest {

    @Test
    void reportsTheVersionOfTheBuildInformation() {

        Properties entries = new Properties();
        entries.setProperty("version", "9.8.7");

        assertThat(controller(new BuildProperties(entries)).health().version())
            .isEqualTo("9.8.7");
    }

    @Test
    void reportsUnknownWithoutBuildInformation() {

        assertThat(controller(null).health().version())
            .isEqualTo(HealthController.UNKNOWN_VERSION);
    }

    @Test
    void reportsUnknownWhenTheBuildInformationHasNoVersion() {

        assertThat(controller(new BuildProperties(new Properties())).health().version())
            .isEqualTo(HealthController.UNKNOWN_VERSION);
    }

    private static HealthController controller(BuildProperties build) {

        DefaultListableBeanFactory beans = new DefaultListableBeanFactory();

        if (build != null) {
            beans.registerSingleton("buildProperties", build);
        }

        return new HealthController(beans.getBeanProvider(BuildProperties.class));
    }
}
