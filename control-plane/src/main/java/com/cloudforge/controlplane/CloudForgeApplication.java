
package com.cloudforge.controlplane;

import java.util.TimeZone;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

import com.cloudforge.controlplane.config.AuditProperties;
import com.cloudforge.controlplane.config.GatewayProperties;
import com.cloudforge.controlplane.config.NodeProperties;
import com.cloudforge.controlplane.config.SecurityProperties;
import com.cloudforge.controlplane.config.HealthMonitorProperties;
import com.cloudforge.controlplane.config.MetricRetentionProperties;
import com.cloudforge.controlplane.config.MonitoringProperties;
import com.cloudforge.controlplane.config.OperatorProperties;
import com.cloudforge.controlplane.config.ProvisioningProperties;
import com.cloudforge.controlplane.config.StorageProperties;
import com.cloudforge.controlplane.config.WorkloadProperties;

@SpringBootApplication
@EnableConfigurationProperties({
        AuditProperties.class,
        SecurityProperties.class,
        NodeProperties.class,
        HealthMonitorProperties.class,
        MetricRetentionProperties.class,
        OperatorProperties.class,
        GatewayProperties.class,
        MonitoringProperties.class,
        ProvisioningProperties.class,
        StorageProperties.class,
        WorkloadProperties.class
})
public class CloudForgeApplication {

    public static void main(String[] args) {

        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));

        SpringApplication.run(CloudForgeApplication.class, args);
    }
}
