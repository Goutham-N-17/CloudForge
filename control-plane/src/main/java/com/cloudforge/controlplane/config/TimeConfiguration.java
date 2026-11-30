
package com.cloudforge.controlplane.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

/**
 * Provides the application's injectable UTC clock.
 *
 * Business services should receive this clock through
 * constructor dependency injection instead of directly
 * accessing the system clock.
 */
@Configuration(proxyBeanMethods = false)
public class TimeConfiguration {

    /**
     * Production clock backed by the system UTC clock.
     */
    @Bean
    public Clock applicationClock() {

        return Clock.systemUTC();
    }
}
