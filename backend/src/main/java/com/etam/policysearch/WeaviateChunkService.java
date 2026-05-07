package com.etam.policysearch;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.OffsetDateTime;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class WeaviateChunkService {

    private static final String CLASS_NAME = "PolicyChunk";

    private final WebClient weaviateWebClient;

    public WeaviateChunkService(@Qualifier("weaviateWebClient") WebClient weaviateWebClient) {
        this.weaviateWebClient = weaviateWebClient;
    }

    public Mono<Void> deleteChunksForSource(String sourceFile, String tenant) {
        Map<String, Object> body = Map.of(
            "match", Map.of(
                "class", CLASS_NAME,
                "where", Map.of(
                    "path", List.of("sourceFile"),
                    "operator", "Equal",
                    "valueText", sourceFile
                )
            ),
            "output", "minimal"
        );

        return weaviateWebClient.method(HttpMethod.DELETE)
            .uri(uriBuilder -> uriBuilder
                .path("/v1/batch/objects")
                .queryParam("tenant", normalizeTenant(tenant))
                .queryParam("dryRun", false)
                .build())
            .bodyValue(body)
            .retrieve()
            .bodyToMono(String.class)
            .then()
            .onErrorResume(error -> Mono.empty());
    }

    /**
     * Stores a policy chunk. The content vector is generated automatically by Weaviate's
     * text2vec-huggingface module — no explicit vector is supplied.
     */
    public Mono<String> storeChunk(String documentTitle,
                                   String sourceFile,
                                   int chunkIndex,
                                   String content,
                                   int pageNumber,
                                   String tenant) {
        String id = stableId(normalizeTenant(tenant) + "|" + sourceFile + "|" + chunkIndex + "|" + sha256(content));
        Map<String, Object> body = Map.of(
            "id", id,
            "class", CLASS_NAME,
            "tenant", normalizeTenant(tenant),
            "properties", Map.of(
                "documentTitle", documentTitle,
                "sourceFile",    sourceFile,
                "chunkIndex",    chunkIndex,
                "pageNumber",    pageNumber,
                "content",       content,
                "contentHash",   sha256(content),
                "ingestedAt",    OffsetDateTime.now().toString()
            )
        );

        return weaviateWebClient.post()
            .uri(uriBuilder -> uriBuilder
                .path("/v1/objects")
                .queryParam("tenant", normalizeTenant(tenant))
                .build())
            .bodyValue(body)
            .retrieve()
            .onStatus(HttpStatusCode::isError, response -> mapWeaviateError(response, id))
            .bodyToMono(String.class)
            .thenReturn(id);
    }

    private Mono<? extends Throwable> mapWeaviateError(ClientResponse response, String id) {
        return response.bodyToMono(String.class)
            .defaultIfEmpty("")
            .map(body -> new IllegalStateException(
                "Weaviate chunk insert failed for " + id
                    + " with HTTP " + response.statusCode().value()
                    + (body.isBlank() ? "" : ": " + body)
            ));
    }

    private String normalizeTenant(String tenant) {
        return tenant == null || tenant.isBlank() ? "global" : tenant;
    }

    private String stableId(String value) {
        return UUID.nameUUIDFromBytes(value.getBytes(StandardCharsets.UTF_8)).toString();
    }

    private String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }
}
