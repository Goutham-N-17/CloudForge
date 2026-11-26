package com.cloudforge.controlplane;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class CloudForgeApplication {

    public static void main(String[] args) {

        SpringApplication.run(
            CloudForgeApplication.class,
            args
        );
    }
}
