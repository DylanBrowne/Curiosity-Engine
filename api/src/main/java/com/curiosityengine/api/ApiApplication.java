package com.curiosityengine.api;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/** The read-only web API over the curated graph. */
@SpringBootApplication
@ConfigurationPropertiesScan
public class ApiApplication {

    /**
     * Stops the start if no password is set. The datasource settings alone would not: there an unknown variable stays as
     * text, so the program would start and fail at its first request. {@code @Value} fails here and names the variable.
     */
    ApiApplication(@Value("${spring.datasource.password}") String password) {
    }

    public static void main(String[] args) {
        SpringApplication.run(ApiApplication.class, args);
    }
}
