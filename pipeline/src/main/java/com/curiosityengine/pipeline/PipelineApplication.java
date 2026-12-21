package com.curiosityengine.pipeline;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * Entry point for the Curiosity-Engine ingestion pipeline.
 *
 * <p>This is a command-line application, not a web server: it runs a job, records the outcome in
 * {@code ops.pipeline_runs}, and exits.
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class PipelineApplication {

    public static void main(String[] args) {
        // Propagate the command's exit code (see PipelineCommand) to the OS so scripts and schedulers can react.
        System.exit(SpringApplication.exit(SpringApplication.run(PipelineApplication.class, args)));
    }
}
