package com.cloudforge.controlplane.config;

import com.cloudforge.controlplane.auth.web.ProjectAuthenticationInterceptor;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Protects every API path that a project can use for itself.
 */
@Configuration(proxyBeanMethods = false)
public class ProjectAccessConfiguration
        implements WebMvcConfigurer {

    private final ProjectAuthenticationInterceptor interceptor;

    public ProjectAccessConfiguration(
            ProjectAuthenticationInterceptor interceptor
    ) {
        this.interceptor = interceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(interceptor)
                .addPathPatterns(
                        "/api/v1/projects/*/databases/**",
                        "/api/v1/projects/*/storage"
                );
    }
}
