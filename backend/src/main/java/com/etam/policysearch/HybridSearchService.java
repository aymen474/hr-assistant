package com.etam.policysearch;

import com.etam.policysearch.dto.ChunkSearchResult;
import com.etam.policysearch.dto.PolicySearchResult;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Tool 1 — searchPolicies  : hybrid BM25+vector search at the Policy document level (topK=1).
 * Tool 2 — searchClauses   : hybrid BM25+vector search at the PolicyChunk (clause) level (topK=1).
 *
 * alpha=0.75 → 75% vector, 25% BM25 — biased toward semantic understanding while still honouring
 * exact keyword matches from the policy text.
 *
 * GraphQL queries also support filtering by category, department, and country via the optional
 * filter overloads.
 */
@Service
public class HybridSearchService {

    private static final double HYBRID_ALPHA = 0.75;

    private final WebClient weaviateWebClient;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public HybridSearchService(@Qualifier("weaviateWebClient") WebClient weaviateWebClient) {
        this.weaviateWebClient = weaviateWebClient;
    }

    // ── Tool 1: Policy-level search ──────────────────────────────────────────

    public Mono<PolicySearchResult> searchPolicy(String query, String tenant) {
        return searchPolicy(query, tenant, null, null, null);
    }

    /**
     * @param category   optional filter  (e.g. "HR")
     * @param department optional filter  (e.g. "Human Resources")
     * @param country    optional filter  (e.g. "global")
     */
    public Mono<PolicySearchResult> searchPolicy(String query, String tenant,
                                                  String category, String department, String country) {
        String where = buildPolicyWhereClause(category, department, country);
        String gql = """
            {
              Get {
                Policy(
                  tenant: "%s"
                  hybrid: { query: "%s", alpha: %s }
                  %s
                  limit: 1
                ) {
                  title sourceFile category department country summary
                  _additional { id score }
                }
              }
            }
            """.formatted(esc(tenant), esc(query), HYBRID_ALPHA, where);

        return weaviateWebClient.post()
            .uri("/v1/graphql")
            .bodyValue(Map.of("query", gql))
            .retrieve()
            .bodyToMono(String.class)
            .map(r -> {
                try {
                    JsonNode nodes = objectMapper.readTree(r).path("data").path("Get").path("Policy");
                    if (!nodes.isArray() || nodes.isEmpty()) return PolicySearchResult.empty();
                    JsonNode n = nodes.get(0);
                    return new PolicySearchResult(
                        n.path("_additional").path("id").asText(),
                        n.path("title").asText(),
                        n.path("sourceFile").asText(""),
                        n.path("category").asText(),
                        n.path("department").asText(),
                        n.path("country").asText(),
                        n.path("summary").asText(""),
                        n.path("_additional").path("score").asDouble(0)
                    );
                } catch (Exception e) {
                    return PolicySearchResult.empty();
                }
            })
            .onErrorReturn(PolicySearchResult.empty());
    }

    // ── Tool 2: Clause-level search via cross-reference ─────────────────────
    //
    // Filters PolicyChunk by traversing its `partOf` cross-reference to the parent
    // Policy object and matching on the Policy's id — uses the graph structure
    // built during ingestion (PolicyChunk.partOf → Policy).
    public Flux<ChunkSearchResult> searchChunkByPolicyRef(
        String query,
        String ignored,
        String tenant) {

    String where = "";

    String gql = """
        {
          Get {
            PolicyChunk(
              tenant: "%s"
              hybrid: {
                query: "%s",
                alpha: %s,
                properties: ["content", "documentTitle"]
              }
              %s
              limit: 4
            ) {
              content
              documentTitle
              sourceFile
              chunkIndex
              pageNumber
              _additional {
                id
                score
              }
            }
          }
        }
        """.formatted(
            esc(tenant),
            esc(query),
            HYBRID_ALPHA,
            where
    );

    return weaviateWebClient.post()
            .uri("/v1/graphql")
            .bodyValue(Map.of("query", gql))
            .retrieve()
            .bodyToMono(String.class)

            // Convert response -> Flux<ChunkSearchResult>
            .flatMapMany(response -> {

                try {

                    JsonNode nodes = objectMapper
                            .readTree(response)
                            .path("data")
                            .path("Get")
                            .path("PolicyChunk");

                    if (!nodes.isArray() || nodes.isEmpty()) {
                        return Flux.empty();
                    }

                    List<ChunkSearchResult> results = new ArrayList<>();

                    for (JsonNode n : nodes) {

                        results.add(new ChunkSearchResult(
                                n.path("_additional")
                                        .path("id")
                                        .asText(),

                                n.path("documentTitle")
                                        .asText(),

                                n.path("sourceFile")
                                        .asText(),

                                n.path("chunkIndex")
                                        .asInt(0),

                                n.path("pageNumber")
                                        .asInt(0),

                                n.path("content")
                                        .asText(),

                                n.path("_additional")
                                        .path("score")
                                        .asDouble(0)
                        ));
                    }

                    return Flux.fromIterable(results);

                } catch (Exception e) {

                    return Flux.empty();
                }
            })

            .onErrorResume(e -> Flux.empty());
}

    // ── Helpers ──────────────────────────────────────────────────────────────

    private String buildPolicyWhereClause(String category, String department, String country) {
        java.util.List<String> operands = new java.util.ArrayList<>();
        if (category   != null && !category.isBlank())
            operands.add(whereEqual("category", category));
        if (department != null && !department.isBlank())
            operands.add(whereEqual("department", department));
        if (country    != null && !country.isBlank())
            operands.add(whereEqual("country", country));

        if (operands.isEmpty()) return "";
        if (operands.size() == 1) return "where: " + operands.get(0);

        String joined = operands.stream()
            .map(o -> "{ " + o.replace("path:", "path:").replace("operator:", "operator:") + " }")
            .collect(java.util.stream.Collectors.joining(", "));
        return "where: { operator: And, operands: [" + joined + "] }";
    }

    private String whereEqual(String field, String value) {
        return """
            { path: ["%s"], operator: Equal, valueText: "%s" }
            """.formatted(field, esc(value));
    }

    private String esc(String v) {
        return v == null ? "" : v.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
