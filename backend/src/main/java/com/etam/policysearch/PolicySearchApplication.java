package com.etam.policysearch;

import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Profile;

@SpringBootApplication
public class PolicySearchApplication {

	public static void main(String[] args) {
		SpringApplication.run(PolicySearchApplication.class, args);
	}

	// Only runs when the app starts normally (not via the CLI ingest command)
	@Bean
	@Profile("!cli")
	ApplicationRunner startupIngestionRunner(PdfIngestionService pdfIngestionService) {
		return args -> {
			System.out.println("[STARTUP] Starting PDF ingestion...");
			pdfIngestionService.ingestPdfs()
				.subscribe(
					result -> System.out.println("[STARTUP] Ingestion complete: " + result),
					err    -> System.err.println("[STARTUP] Ingestion error: " + err.getMessage())
				);
		};
	}
}
