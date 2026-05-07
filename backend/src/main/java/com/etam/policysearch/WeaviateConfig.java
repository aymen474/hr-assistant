package com.etam.policysearch;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.reactive.function.client.WebClient;

@Configuration
public class WeaviateConfig {

    @Value("${weaviate.url}")
    private String weaviateUrl;

    @Value("${weaviate.api-key}")
    private String weaviateApiKey;

    @Value("${huggingface.api-key}")
    private String hfApiKey;

    @Bean
    public WebClient weaviateWebClient() {
        return WebClient.builder()
            .baseUrl(weaviateUrl)
            .defaultHeader("Authorization", "Bearer " + weaviateApiKey)
            .defaultHeader("X-HuggingFace-Api-Key", hfApiKey)
            .defaultHeader("Content-Type", "application/json")
            .codecs(c -> c.defaultCodecs().maxInMemorySize(10 * 1024 * 1024))
            .build();
    }

    @Bean
    public WebClient huggingFaceInferenceClient() {
        return WebClient.builder()
            .baseUrl("https://router.huggingface.co/hf-inference")
            .defaultHeader("Authorization", "Bearer " + hfApiKey)
            .defaultHeader("Content-Type", "application/json")
            .build();
    }

    @Bean
    public WebClient geminiWebClient() {
        return WebClient.builder()
            .baseUrl("https://generativelanguage.googleapis.com")
            .defaultHeader("Content-Type", "application/json")
            .codecs(c -> c.defaultCodecs().maxInMemorySize(10 * 1024 * 1024))
            .build();
    }
}
