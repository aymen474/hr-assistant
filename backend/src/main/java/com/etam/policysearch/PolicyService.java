package com.etam.policysearch;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class PolicyService {

    private static final String CLASS_NAME  = "Policy";
    private static final String CHUNK_CLASS = "PolicyChunk";

    private final WebClient weaviateWebClient;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public PolicyService(@Qualifier("weaviateWebClient") WebClient weaviateWebClient) {
        this.weaviateWebClient = weaviateWebClient;
    }

    // ── Ingestion status ──────────────────────────────────────────────────────

    public enum IngestionStatus { MISSING, NEEDS_SUMMARY, NEEDS_CHUNKS, COMPLETE }

    public record PolicyStatus(String id, IngestionStatus status) {
        static final PolicyStatus NOT_FOUND = new PolicyStatus("", IngestionStatus.MISSING);
        boolean exists()           { return !id.isBlank(); }
        boolean needsFullIngest()  { return status == IngestionStatus.MISSING || status == IngestionStatus.NEEDS_CHUNKS; }
        boolean needsSummaryPatch(){ return status == IngestionStatus.NEEDS_SUMMARY; }
        boolean isComplete()       { return status == IngestionStatus.COMPLETE; }
        // kept for callers that only care whether a policy exists
        boolean hasSummary()       { return status == IngestionStatus.NEEDS_CHUNKS || status == IngestionStatus.COMPLETE; }
    }

    /**
     * Two-query pre-flight check:
     *  1. Fetch policy id + summary
     *  2. If found, check whether at least one PolicyChunk exists for the same sourceFile
     *
     * Returns MISSING / NEEDS_SUMMARY / NEEDS_CHUNKS / COMPLETE.
     */
    public Mono<PolicyStatus> checkStatus(String sourceFile, String tenant) {
        String gql = """
            { Get { Policy(tenant: "%s", where: {path: ["sourceFile"], operator: Equal, valueText: "%s"}, limit: 1) {
              _additional { id }
              summary
            } } }
            """.formatted(esc(tenant), esc(sourceFile));

        return weaviateWebClient.post()
            .uri("/v1/graphql")
            .bodyValue(Map.of("query", gql))
            .retrieve()
            .bodyToMono(String.class)
            .flatMap(r -> {
                try {
                    JsonNode nodes = objectMapper.readTree(r).path("data").path("Get").path("Policy");
                    if (!nodes.isArray() || nodes.isEmpty()) return Mono.just(PolicyStatus.NOT_FOUND);
                    JsonNode n = nodes.get(0);
                    String id      = n.path("_additional").path("id").asText("");
                    String summary = n.path("summary").asText("");

                    if (id.isBlank()) return Mono.just(PolicyStatus.NOT_FOUND);
                    if (summary.isBlank()) return Mono.just(new PolicyStatus(id, IngestionStatus.NEEDS_SUMMARY));

                    // Summary exists — check whether chunks are stored
                    return hasChunks(sourceFile, tenant)
                        .map(chunksExist -> new PolicyStatus(id,
                            chunksExist ? IngestionStatus.COMPLETE : IngestionStatus.NEEDS_CHUNKS));
                } catch (Exception e) {
                    return Mono.just(PolicyStatus.NOT_FOUND);
                }
            })
            .onErrorReturn(PolicyStatus.NOT_FOUND);
    }

    private Mono<Boolean> hasChunks(String sourceFile, String tenant) {
        String gql = """
            { Get { PolicyChunk(tenant: "%s",
              where: {path: ["sourceFile"], operator: Equal, valueText: "%s"},
              limit: 1) { chunkIndex } } }
            """.formatted(esc(tenant), esc(sourceFile));

        return weaviateWebClient.post()
            .uri("/v1/graphql")
            .bodyValue(Map.of("query", gql))
            .retrieve()
            .bodyToMono(String.class)
            .map(r -> {
                try {
                    JsonNode nodes = objectMapper.readTree(r).path("data").path("Get").path("PolicyChunk");
                    return nodes.isArray() && !nodes.isEmpty();
                } catch (Exception e) {
                    return false;
                }
            })
            .onErrorReturn(false);
    }

    public Mono<Boolean> exists(String sourceFile, String tenant) {
        return checkStatus(sourceFile, tenant).map(PolicyStatus::exists);
    }

    // ── Summary patch (PATCH existing node) ──────────────────────────────────

    /**
     * Patches the summary text on an existing Policy node.
     * Weaviate re-vectorizes automatically via text2vec-huggingface.
     */
    public Mono<Void> patchSummary(String policyId, String summary, String tenant) {
        Map<String, Object> body = Map.of(
            "class", CLASS_NAME,
            "properties", Map.of("summary", summary)
        );
        String uri = "/v1/objects/" + CLASS_NAME + "/" + policyId + "?tenant=" + tenant;
        return weaviateWebClient.patch()
            .uri(uri)
            .bodyValue(body)
            .retrieve()
            .bodyToMono(String.class)
            .then()
            .onErrorResume(e -> {
                System.out.println("WARN: failed to patch summary for " + policyId + ": " + e.getMessage());
                return Mono.empty();
            });
    }

    // ── Create ───────────────────────────────────────────────────────────────

    /**
     * Creates a Policy node. The vector is generated automatically by Weaviate's
     * text2vec-huggingface module from the title and summary properties.
     */
    public Mono<String> createPolicy(String title, String sourceFile, String tenant, String summary) {
        String id = stableId(tenant + "|policy|" + sourceFile);
        Map<String, Object> properties = new java.util.HashMap<>();
        properties.put("title",      title);
        properties.put("sourceFile", sourceFile);
        properties.put("category",   classifyCategory(title));
        properties.put("department", classifyDepartment(title));
        properties.put("country",    "global");
        properties.put("summary",    summary != null ? summary : "");
        properties.put("ingestedAt", OffsetDateTime.now().toString());

        Map<String, Object> body = new java.util.HashMap<>();
        body.put("id",         id);
        body.put("class",      CLASS_NAME);
        body.put("tenant",     tenant);
        body.put("properties", properties);

        return weaviateWebClient.post()
            .uri(u -> u.path("/v1/objects").queryParam("tenant", tenant).build())
            .bodyValue(body)
            .retrieve()
            .bodyToMono(String.class)
            .thenReturn(id)
            .onErrorReturn(id);
    }

    // ── Delete ───────────────────────────────────────────────────────────────

    public Mono<Void> deletePolicy(String sourceFile, String tenant) {
        Map<String, Object> body = Map.of(
            "match", Map.of(
                "class", CLASS_NAME,
                "where", Map.of("path", List.of("sourceFile"), "operator", "Equal", "valueText", sourceFile)
            ),
            "output", "minimal"
        );
        return weaviateWebClient.method(HttpMethod.DELETE)
            .uri(u -> u.path("/v1/batch/objects").queryParam("tenant", tenant).queryParam("dryRun", false).build())
            .bodyValue(body)
            .retrieve()
            .bodyToMono(String.class)
            .then()
            .onErrorResume(e -> Mono.empty());
    }

    // ── Cross-reference linking ───────────────────────────────────────────────

    public Mono<Void> linkChunkToPolicy(String policyId, String chunkId, String tenant) {
        Mono<Void> chunkToPolicy = addRef(
            CHUNK_CLASS, chunkId, "partOf",
            CLASS_NAME, policyId, tenant
        );
        Mono<Void> policyToChunk = addRef(
            CLASS_NAME, policyId, "hasChunks",
            CHUNK_CLASS, chunkId, tenant
        );
        return chunkToPolicy.then(policyToChunk);
    }

    // ── Document preview (first ~5000 chars) ─────────────────────────────────

    public Mono<String> getDocumentPreview(String sourceFile, String tenant) {
        String gql = """
            {
              Get {
                PolicyChunk(
                  tenant: "%s"
                  where: { path: ["sourceFile"], operator: Equal, valueText: "%s" }
                  sort: [{ path: ["chunkIndex"], order: asc }]
                  limit: 6
                ) {
                  content chunkIndex
                }
              }
            }
            """.formatted(esc(tenant), esc(sourceFile));

        return weaviateWebClient.post()
            .uri("/v1/graphql")
            .bodyValue(Map.of("query", gql))
            .retrieve()
            .bodyToMono(String.class)
            .map(response -> {
                try {
                    JsonNode nodes = objectMapper.readTree(response)
                        .path("data").path("Get").path("PolicyChunk");
                    if (!nodes.isArray() || nodes.isEmpty()) return "";

                    StringBuilder sb = new StringBuilder();
                    for (JsonNode n : nodes) {
                        String content = n.path("content").asText("");
                        if (sb.length() + content.length() > 5000) {
                            sb.append(content, 0, 5000 - sb.length());
                            break;
                        }
                        sb.append(content).append("\n\n");
                    }
                    return sb.toString().trim();
                } catch (Exception e) {
                    return "";
                }
            })
            .onErrorReturn("");
    }

    // ── SIMILAR_TO computation ────────────────────────────────────────────────

    public Mono<Void> computeSimilarPoliciesForAll(String tenant) {
        String gql = """
            { Get { Policy(tenant: "%s", limit: 200) {
              title sourceFile
              _additional { id vector }
            } } }
            """.formatted(esc(tenant));

        return weaviateWebClient.post()
            .uri("/v1/graphql")
            .bodyValue(Map.of("query", gql))
            .retrieve()
            .bodyToMono(String.class)
            .flatMap(response -> {
                List<PolicyVector> all = parsePolicyVectors(response);
                if (all.size() < 2) return Mono.empty();

                System.out.println("Computing SIMILAR_TO for " + all.size() + " policies...");
                return Flux.fromIterable(all)
                    .concatMap(pv -> findAndLinkSimilar(pv, all, tenant))
                    .then();
            })
            .onErrorResume(e -> {
                System.out.println("SIMILAR_TO computation skipped: " + e.getMessage());
                return Mono.empty();
            });
    }

    private Mono<Void> findAndLinkSimilar(PolicyVector source, List<PolicyVector> all, String tenant) {
        record Scored(String id, double similarity) {}

        List<Scored> scored = all.stream()
            .filter(pv -> !pv.id().equals(source.id()))
            .map(pv -> new Scored(pv.id(), cosineSimilarity(source.vector(), pv.vector())))
            .sorted((a, b) -> Double.compare(b.similarity(), a.similarity()))
            .limit(3)
            .filter(s -> s.similarity() > 0.65)
            .toList();

        return Flux.fromIterable(scored)
            .concatMap(s -> addRef(CLASS_NAME, source.id(), "similarTo", CLASS_NAME, s.id(), tenant))
            .then();
    }

    // ── Helpers ──────────────────────────────────────────────────────────────

    private Mono<Void> addRef(String fromClass, String fromId,
                               String refName,
                               String toClass, String toId,
                               String tenant) {
        Map<String, Object> beacon = Map.of("beacon", "weaviate://localhost/" + toClass + "/" + toId);
        return weaviateWebClient.post()
            .uri("/v1/objects/{cls}/{id}/references/{ref}?tenant={t}", fromClass, fromId, refName, tenant)
            .bodyValue(beacon)
            .retrieve()
            .bodyToMono(String.class)
            .then()
            .onErrorResume(e -> Mono.empty());
    }

    private List<PolicyVector> parsePolicyVectors(String response) {
        List<PolicyVector> result = new ArrayList<>();
        try {
            JsonNode policies = objectMapper.readTree(response).path("data").path("Get").path("Policy");
            for (JsonNode p : policies) {
                String id = p.path("_additional").path("id").asText();
                JsonNode vecNode = p.path("_additional").path("vector");
                if (id.isBlank() || !vecNode.isArray()) continue;
                List<Double> vec = new ArrayList<>();
                for (JsonNode v : vecNode) vec.add(v.asDouble());
                result.add(new PolicyVector(id, vec));
            }
        } catch (Exception ignored) {}
        return result;
    }

    private double cosineSimilarity(List<Double> a, List<Double> b) {
        if (a.size() != b.size() || a.isEmpty()) return 0.0;
        double dot = 0, normA = 0, normB = 0;
        for (int i = 0; i < a.size(); i++) {
            dot  += a.get(i) * b.get(i);
            normA += a.get(i) * a.get(i);
            normB += b.get(i) * b.get(i);
        }
        double denom = Math.sqrt(normA) * Math.sqrt(normB);
        return denom == 0 ? 0.0 : dot / denom;
    }

    // ── Category / department classification ─────────────────────────────────

    private String classifyCategory(String title) {
        String t = title.toLowerCase();
        if (contains(t, "computer", "byod", "digital", "software", "device")) return "IT";
        if (contains(t, "leave", "overtime", "probation", "termination", "affirmative", "hr ")) return "HR";
        if (contains(t, "vehicle", "equipment", "fall", "drug", "alcohol", "safety", "protection")) return "Safety";
        if (contains(t, "credit", "meal", "entertainment", "expense", "financial", "finance")) return "Finance";
        return "General";
    }

    private String classifyDepartment(String title) {
        String t = title.toLowerCase();
        if (contains(t, "vehicle", "equipment", "fall")) return "Operations";
        if (contains(t, "computer", "byod", "software", "device")) return "IT";
        if (contains(t, "leave", "overtime", "probation", "affirmative")) return "Human Resources";
        if (contains(t, "credit", "meal", "entertainment", "expense")) return "Finance";
        return "All";
    }

    private boolean contains(String text, String... keywords) {
        for (String kw : keywords) if (text.contains(kw)) return true;
        return false;
    }

    private String stableId(String value) {
        return UUID.nameUUIDFromBytes(value.getBytes(StandardCharsets.UTF_8)).toString();
    }

    private String esc(String v) {
        return v == null ? "" : v.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private record PolicyVector(String id, List<Double> vector) {}
}
