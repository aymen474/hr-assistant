package com.etam.policysearch;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.context.ConfigurableApplicationContext;

import java.util.Map;

/**
 * Standalone CLI entry point for the ingestion pipeline.
 *
 * Starts a non-web Spring context (schema init runs, no HTTP server),
 * runs the full ingestion pipeline, then exits.
 *
 * Usage:
 *   mvn exec:java@ingest
 */
public class IngestionCli {

    public static void main(String[] args) {
        SpringApplication app = new SpringApplication(PolicySearchApplication.class);
        app.setWebApplicationType(WebApplicationType.NONE);
        app.setAdditionalProfiles("cli");

        System.out.println("[CLI] Starting ingestion pipeline...");

        try (ConfigurableApplicationContext ctx = app.run(args)) {
            PdfIngestionService ingestionService = ctx.getBean(PdfIngestionService.class);

            Map<String, Integer> result = ingestionService.ingestPdfs()
                .doOnError(e -> System.err.println("[CLI] Ingestion error: " + e.getMessage()))
                .block();

            System.out.println("[CLI] Done — " + result);
        } catch (Exception e) {
            System.err.println("[CLI] Fatal: " + e.getMessage());
            System.exit(1);
        }

        System.exit(0);
    }
}
