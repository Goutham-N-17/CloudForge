package com.cloudforge.controlplane.config;

import com.cloudforge.controlplane.audit.web.AuditInterceptor;

import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Runs the audit interceptor before every authentication, so that
 * it also sees the requests that the authentication refuses.
 */
@Configuration(proxyBeanMethods = false)
public class AuditConfiguration implements WebMvcConfigurer {

    private final AuditInterceptor interceptor;

    public AuditConfiguration(AuditInterceptor interceptor) {
        this.interceptor = interceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(interceptor)
                .addPathPatterns("/api/v1/projects/**")
                .order(Ordered.HIGHEST_PRECEDENCE);
    }
}
