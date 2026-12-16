package com.cloudforge.controlplane.config;

import com.cloudforge.controlplane.auth.web.GatewayAuthenticationInterceptor;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Protects every API path that the gateway uses.
 */
@Configuration(proxyBeanMethods = false)
public class GatewayAccessConfiguration
        implements WebMvcConfigurer {

    private final GatewayAuthenticationInterceptor interceptor;

    public GatewayAccessConfiguration(
            GatewayAuthenticationInterceptor interceptor
    ) {
        this.interceptor = interceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(interceptor)
                .addPathPatterns("/api/v1/gateway/**");
    }
}
