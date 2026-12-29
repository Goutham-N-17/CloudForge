package com.cloudforge.controlplane.config;

import com.cloudforge.controlplane.auth.web.OperatorAuthenticationInterceptor;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Protects every API path that operators use.
 */
@Configuration(proxyBeanMethods = false)
public class OperatorAccessConfiguration
        implements WebMvcConfigurer {

    private final OperatorAuthenticationInterceptor interceptor;

    public OperatorAccessConfiguration(
            OperatorAuthenticationInterceptor interceptor
    ) {
        this.interceptor = interceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(interceptor)
                .addPathPatterns(
                        "/api/v1/audit/**",
                        "/api/v1/deployments/**",
                        "/api/v1/nodes/**",
                        "/api/v1/overview",
                        "/api/v1/projects",
                        "/api/v1/projects/*/tokens/**",
                        "/api/v1/provisioning/**"
                );
    }
}
