
package com.cloudforge.controlplane;

import java.util.TimeZone;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

import com.cloudforge.controlplane.config.NodeProperties;
import com.cloudforge.controlplane.config.SecurityProperties;

@SpringBootApplication
@EnableConfigurationProperties({
        SecurityProperties.class,
        NodeProperties.class
})
public class CloudForgeApplication {

    public static void main(String[] args) {

        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));

        SpringApplication.run(CloudForgeApplication.class, args);
    }
}
