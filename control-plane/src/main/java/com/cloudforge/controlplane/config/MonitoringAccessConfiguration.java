package com.cloudforge.controlplane.config;

import com.cloudforge.controlplane.auth.web.MonitoringAuthenticationInterceptor;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Protects every path of the monitoring API.
 */
@Configuration(proxyBeanMethods = false)
public class MonitoringAccessConfiguration
        implements WebMvcConfigurer {

    private final MonitoringAuthenticationInterceptor interceptor;

    public MonitoringAccessConfiguration(
            MonitoringAuthenticationInterceptor interceptor
    ) {
        this.interceptor = interceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(interceptor)
                .addPathPatterns("/api/v1/monitoring/**");
    }
}
