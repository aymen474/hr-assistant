package com.etam.policysearch;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;

@Component
public class WeaviateSchemaInitializer {

    private static final String CHUNK_CLASS  = "PolicyChunk";
    private static final String POLICY_CLASS = "Policy";
    private static final String TENANT       = "global";
    private static final String HF_MODEL     = "sentence-transformers/all-MiniLM-L6-v2";

    private final WebClient weaviateWebClient;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public WeaviateSchemaInitializer(@Qualifier("weaviateWebClient") WebClient weaviateWebClient) {
        this.weaviateWebClient = weaviateWebClient;
    }

    @PostConstruct
    public void initializeSchema() {
        weaviateWebClient.get()
            .uri("/v1/schema")
            .retrieve()
            .bodyToMono(String.class)
            .map(this::readJson)
            .flatMap(schema -> {
                Set<String> existing = existingClasses(schema);

                // If either class exists with the wrong vectorizer, delete both and start fresh.
                // Weaviate does not allow in-place vectorizer changes; the class must be recreated.
                boolean chunkStale  = existing.contains(CHUNK_CLASS)  && !hasCorrectVectorizer(schema, CHUNK_CLASS);
                boolean policyStale = existing.contains(POLICY_CLASS) && !hasCorrectVectorizer(schema, POLICY_CLASS);

                if (chunkStale || policyStale) {
                    System.out.println("Schema migration: vectorizer changed to text2vec-huggingface — recreating classes (existing data will be re-ingested).");
                    // Delete both; cross-refs between them make isolated deletion order fragile.
                    return deleteClass(POLICY_CLASS)
                        .then(deleteClass(CHUNK_CLASS))
                        .then(setupSchema(Set.of(), readJson("{}")));
                }

                return setupSchema(existing, schema);
            })
            .doOnSuccess(u -> System.out.println("Weaviate schema ready (PolicyChunk + Policy with graph cross-refs)."))
            .doOnError(e -> System.out.println("Weaviate schema init failed: " + e.getMessage()))
            .block();
    }

    private Mono<Void> setupSchema(Set<String> existing, JsonNode schema) {
        // Step 1 — PolicyChunk (no partOf yet; Policy must exist first)
        Mono<Void> step1 = existing.contains(CHUNK_CLASS)
            ? ensureMissingChunkProperties(schema)
            : createClass(policyChunkSchema());

        // Step 2 — Policy (references PolicyChunk via hasChunks)
        Mono<Void> step2 = step1.then(
            existing.contains(POLICY_CLASS)
                ? ensureMissingPolicyProperties(schema)
                : createClass(policySchema())
        );

        // Step 3 — Add partOf cross-ref to PolicyChunk (idempotent; 422 silently ignored)
        Mono<Void> step3 = step2.then(
            addProperty(CHUNK_CLASS, crossRefProperty("partOf", POLICY_CLASS, "Policy this chunk belongs to."))
        );

        // Step 4 — Create the global tenant on both classes
        return step3
            .then(createTenantIfNeeded(CHUNK_CLASS))
            .then(createTenantIfNeeded(POLICY_CLASS));
    }

    // ── Schema creation / deletion ───────────────────────────────────────────

    private Mono<Void> deleteClass(String className) {
        return weaviateWebClient.delete()
            .uri("/v1/schema/{cls}", className)
            .retrieve()
            .bodyToMono(String.class)
            .doOnNext(r -> System.out.println("Deleted Weaviate class: " + className))
            .then()
            .onErrorResume(e -> Mono.empty()); // 404 = already gone, safe to ignore
    }

    private Mono<Void> createClass(Map<String, Object> schema) {
        String name = (String) schema.get("class");
        return weaviateWebClient.post()
            .uri("/v1/schema")
            .bodyValue(schema)
            .retrieve()
            .bodyToMono(String.class)
            .doOnNext(r -> System.out.println("Created Weaviate class: " + name))
            .then();
    }

    private Mono<Void> addProperty(String className, Map<String, Object> property) {
        return weaviateWebClient.post()
            .uri("/v1/schema/{cls}/properties", className)
            .bodyValue(property)
            .retrieve()
            .bodyToMono(String.class)
            .then()
            .onErrorResume(e -> Mono.empty()); // 422 = already exists, safe to ignore
    }

    private Mono<Void> createTenantIfNeeded(String className) {
        return weaviateWebClient.post()
            .uri("/v1/schema/{cls}/tenants", className)
            .bodyValue(List.of(Map.of("name", TENANT)))
            .retrieve()
            .bodyToMono(String.class)
            .then()
            .onErrorResume(e -> Mono.empty());
    }

    // ── Idempotent property checks ───────────────────────────────────────────

    private Mono<Void> ensureMissingChunkProperties(JsonNode schema) {
        return Mono.when(
            ensureProperty(CHUNK_CLASS, schema, textProperty("documentTitle", "Document title.", false)),
            ensureProperty(CHUNK_CLASS, schema, textProperty("sourceFile", "Source file name.", false)),
            ensureProperty(CHUNK_CLASS, schema, intProperty("chunkIndex", "Zero-based chunk order.")),
            ensureProperty(CHUNK_CLASS, schema, intProperty("pageNumber", "1-based PDF page where the chunk begins.")),
            ensureProperty(CHUNK_CLASS, schema, textProperty("content", "Chunk text.", true)),
            ensureProperty(CHUNK_CLASS, schema, textProperty("contentHash", "SHA-256 of content.", false)),
            ensureProperty(CHUNK_CLASS, schema, dateProperty("ingestedAt", "Index timestamp."))
        );
    }

    private Mono<Void> ensureMissingPolicyProperties(JsonNode schema) {
        return Mono.when(
            ensureProperty(POLICY_CLASS, schema, textProperty("title", "Policy document title.", true)),
            ensureProperty(POLICY_CLASS, schema, textProperty("sourceFile", "Source PDF filename.", false)),
            ensureProperty(POLICY_CLASS, schema, textProperty("category", "Policy category.", false)),
            ensureProperty(POLICY_CLASS, schema, textProperty("department", "Applicable department.", false)),
            ensureProperty(POLICY_CLASS, schema, textProperty("country", "Applicable country.", false)),
            ensureProperty(POLICY_CLASS, schema, textProperty("summary", "LLM-generated policy summary.", true)),
            ensureProperty(POLICY_CLASS, schema, dateProperty("ingestedAt", "Index timestamp.")),
            ensureProperty(POLICY_CLASS, schema, crossRefProperty("hasChunks", CHUNK_CLASS, "Chunks of this policy.")),
            ensureProperty(POLICY_CLASS, schema, crossRefProperty("similarTo", POLICY_CLASS, "Semantically similar policies.")),
            ensureProperty(POLICY_CLASS, schema, crossRefProperty("relatedTo", POLICY_CLASS, "Related policies.")),
            ensureProperty(POLICY_CLASS, schema, crossRefProperty("overrides", POLICY_CLASS, "Policies this one supersedes."))
        );
    }

    private Mono<Void> ensureProperty(String className, JsonNode schema, Map<String, Object> property) {
        String name = (String) property.get("name");
        boolean exists = StreamSupport.stream(schema.path("classes").spliterator(), false)
            .filter(n -> className.equals(n.path("class").asText()))
            .findFirst()
            .map(cls -> StreamSupport.stream(cls.path("properties").spliterator(), false)
                .anyMatch(p -> name.equals(p.path("name").asText())))
            .orElse(false);
        if (exists) return Mono.empty();
        return addProperty(className, property);
    }

    // ── Schema definitions ───────────────────────────────────────────────────

    private Map<String, Object> policyChunkSchema() {
        return Map.of(
            "class", CHUNK_CLASS,
            "description", "Paragraph-aware policy text chunk, vectorized via text2vec-huggingface on content.",
            "vectorizer", "text2vec-huggingface",
            "moduleConfig", Map.of(
                "text2vec-huggingface", Map.of(
                    "model", HF_MODEL,
                    "options", Map.of("waitForModel", true)
                )
            ),
            "multiTenancyConfig", Map.of("enabled", true),
            "properties", List.of(
                textProperty("documentTitle", "Document title.", false),
                textProperty("sourceFile", "Source file name.", false),
                intProperty("chunkIndex", "Zero-based chunk order."),
                intProperty("pageNumber", "1-based PDF page where the chunk begins."),
                textProperty("content", "Chunk text.", true),
                textProperty("contentHash", "SHA-256 of content.", false),
                dateProperty("ingestedAt", "Index timestamp.")
            )
        );
    }

    private Map<String, Object> policySchema() {
        return Map.of(
            "class", POLICY_CLASS,
            "description", "Top-level policy document, vectorized via text2vec-huggingface on title and summary.",
            "vectorizer", "text2vec-huggingface",
            "moduleConfig", Map.of(
                "text2vec-huggingface", Map.of(
                    "model", HF_MODEL,
                    "options", Map.of("waitForModel", true)
                )
            ),
            "multiTenancyConfig", Map.of("enabled", true),
            "properties", List.of(
                textProperty("title",      "Policy document title.", true),
                textProperty("sourceFile", "Source PDF filename.", false),
                textProperty("category",   "Policy category (HR, IT, Safety, Finance, Legal, General).", false),
                textProperty("department", "Applicable department.", false),
                textProperty("country",    "Applicable country.", false),
                textProperty("summary",    "LLM-generated policy summary.", true),
                dateProperty("ingestedAt", "Index timestamp."),
                crossRefProperty("hasChunks", CHUNK_CLASS,  "Clauses belonging to this policy."),
                crossRefProperty("similarTo", POLICY_CLASS, "Semantically similar policies."),
                crossRefProperty("relatedTo", POLICY_CLASS, "Related policies."),
                crossRefProperty("overrides", POLICY_CLASS, "Policies this one supersedes.")
            )
        );
    }

    // ── Helpers ──────────────────────────────────────────────────────────────

    private boolean hasCorrectVectorizer(JsonNode schema, String className) {
        return StreamSupport.stream(schema.path("classes").spliterator(), false)
            .filter(n -> className.equals(n.path("class").asText()))
            .findFirst()
            .map(n -> "text2vec-huggingface".equals(n.path("vectorizer").asText()))
            .orElse(false);
    }

    private Set<String> existingClasses(JsonNode schema) {
        return StreamSupport.stream(schema.path("classes").spliterator(), false)
            .map(n -> n.path("class").asText())
            .collect(Collectors.toSet());
    }

    private JsonNode readJson(String json) {
        try {
            return objectMapper.readTree(json);
        } catch (Exception e) {
            throw new IllegalStateException("Unable to parse Weaviate schema response", e);
        }
    }

    private Map<String, Object> hfModuleConfig(boolean vectorize) {
        return Map.of(
            "text2vec-huggingface", Map.of(
                "skip", !vectorize,
                "vectorizePropertyName", false
            )
        );
    }

    private Map<String, Object> textProperty(String name, String desc, boolean vectorize) {
        return Map.of(
            "name", name,
            "dataType", List.of("text"),
            "description", desc,
            "moduleConfig", hfModuleConfig(vectorize)
        );
    }

    private Map<String, Object> intProperty(String name, String desc) {
        return Map.of("name", name, "dataType", List.of("int"), "description", desc);
    }

    private Map<String, Object> dateProperty(String name, String desc) {
        return Map.of("name", name, "dataType", List.of("date"), "description", desc);
    }

    private Map<String, Object> crossRefProperty(String name, String targetClass, String desc) {
        return Map.of("name", name, "dataType", List.of(targetClass), "description", desc);
    }
}
