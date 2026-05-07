package com.etam.policysearch;

import com.etam.policysearch.dto.*;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import com.etam.policysearch.dto.ChatRequestDTO.HistoryMessage;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.util.retry.Retry;

import java.time.Duration;
import java.util.*;
import java.util.stream.Collectors;

@Service
public class GeminiAgentService {

    private static final Logger log = LoggerFactory.getLogger(GeminiAgentService.class);

    private final WebClient geminiWebClient;
    private final HybridSearchService hybridSearchService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Value("${gemini.api-key}")
    private String geminiApiKey;

    @Value("${gemini.model:gemini-2.5-pro}")
    private String geminiModel;

    public GeminiAgentService(
            @Qualifier("geminiWebClient") WebClient geminiWebClient,
            HybridSearchService hybridSearchService) {

        this.geminiWebClient = geminiWebClient;
        this.hybridSearchService = hybridSearchService;
    }

    // Conversation memory (cleared per request)
    private final List<Map<String, Object>> conversationMemory = new ArrayList<>();

    // Source chunk accumulator — populated by search_clauses (cleared per request)
    private final List<ChunkSearchResult> lastChunks = new ArrayList<>();

    // Policy-level fallback — populated by search_policy (cleared per request)
    private final List<PolicySearchResult> lastPolicies = new ArrayList<>();

    // =========================================================
    // ENTRY POINT
    // =========================================================

    public Mono<ChatResponseDTO> chat(String question, String tenant,
                                      List<HistoryMessage> history) {
        conversationMemory.clear();
        lastChunks.clear();
        lastPolicies.clear();

        // Prepend up to 5 prior turns as context (user/model alternating)
        if (history != null) {
            history.stream()
                    .limit(5)
                    .forEach(h -> {
                        String role = "assistant".equals(h.role()) ? "model" : "user";
                        conversationMemory.add(Map.of(
                                "role", role,
                                "parts", List.of(Map.of("text",
                                        h.content() == null ? "" : h.content()))
                        ));
                    });
        }

        conversationMemory.add(userMessage(question));

        return runAgentLoop(conversationMemory, tenant)
                .map(answer -> {

                    ChatResponseDTO dto = new ChatResponseDTO();

                    dto.setQuestion(question);
                    dto.setAnswer(answer);

                    if (!lastChunks.isEmpty()) {
                        // Prefer chunk-level results (search_clauses was called)
                        List<PolicyDTO> policies = lastChunks.stream().map(c -> {
                            PolicyDTO p = new PolicyDTO();
                            p.setTitle(c.documentTitle());
                            p.setContent(c.content());
                            p.setScore(c.score());
                            p.setSourceFile(c.sourceFile());
                            p.setPageNumber(c.pageNumber());
                            return p;
                        }).collect(Collectors.toList());
                        dto.setSourcePolicies(policies);
                        dto.setPolicySources(lastChunks.stream()
                                .map(ChunkSearchResult::sourceFile)
                                .filter(s -> s != null && !s.isBlank())
                                .distinct()
                                .collect(Collectors.toList()));
                        dto.setScores(lastChunks.stream()
                                .map(ChunkSearchResult::score)
                                .collect(Collectors.toList()));
                    } else if (!lastPolicies.isEmpty()) {
                        // Fallback: only search_policy was called — still surface sources
                        List<PolicyDTO> policies = lastPolicies.stream().map(pr -> {
                            PolicyDTO p = new PolicyDTO();
                            p.setTitle(pr.title());
                            p.setContent(pr.summary());
                            p.setScore(pr.score());
                            p.setSourceFile(pr.sourceFile());
                            p.setPageNumber(1);
                            return p;
                        }).collect(Collectors.toList());
                        dto.setSourcePolicies(policies);
                        dto.setPolicySources(lastPolicies.stream()
                                .map(PolicySearchResult::sourceFile)
                                .filter(s -> s != null && !s.isBlank())
                                .distinct()
                                .collect(Collectors.toList()));
                        dto.setScores(lastPolicies.stream()
                                .map(PolicySearchResult::score)
                                .collect(Collectors.toList()));
                    } else {
                        dto.setSourcePolicies(List.of());
                        dto.setPolicySources(List.of());
                        dto.setScores(List.of());
                    }

                    return dto;
                })
                .onErrorResume(ex -> {
                    log.error("Gemini agent error for question \"{}\": {}", question, ex.getMessage());
                    ChatResponseDTO dto = new ChatResponseDTO();
                    dto.setQuestion(question);
                    dto.setAnswer(buildErrorMessage(ex));
                    dto.setSourcePolicies(List.of());
                    dto.setPolicySources(List.of());
                    dto.setScores(List.of());
                    return Mono.just(dto);
                });
    }

    private String buildErrorMessage(Throwable ex) {
        if (ex instanceof WebClientResponseException wcEx) {
            int status = wcEx.getStatusCode().value();
            if (status == 503) {
                return "The AI service is temporarily unavailable (503). " +
                       "This usually means the model is overloaded. Please try again in a moment.";
            }
            if (status == 429) {
                return "The AI service has reached its rate limit (429). " +
                       "Please wait a moment before sending another message.";
            }
            if (status == 400) {
                return "The AI service returned a bad request error (400). " +
                       "Please try rephrasing your question.";
            }
            return "The AI service returned an error (" + status + "). Please try again.";
        }
        return "I encountered an unexpected error while processing your request. Please try again.";
    }

    // =========================================================
    // AGENT LOOP
    // =========================================================

    private Mono<String> runAgentLoop(
            List<Map<String, Object>> messages,
            String tenant) {

        return callGemini(messages)
                .flatMap(response -> {

                    try {

                        JsonNode root = objectMapper.readTree(response);

                        JsonNode candidate = root.path("candidates").get(0);

                        JsonNode functionCall =
                                candidate.path("content")
                                        .path("parts")
                                        .get(0)
                                        .path("functionCall");

                        // =================================================
                        // TOOL CALL DETECTED
                        // =================================================

                        if (!functionCall.isMissingNode()) {

                            String functionName =
                                    functionCall.path("name").asText();

                            JsonNode args =
                                    functionCall.path("args");

                            return executeTool(functionName, args, tenant)
                                    .flatMap(toolResult -> {

                                        messages.add(modelFunctionCall(
                                                functionName,
                                                args));

                                        messages.add(toolResponse(
                                                functionName,
                                                toolResult));

                                        return runAgentLoop(messages, tenant);
                                    });
                        }

                        // =================================================
                        // FINAL ANSWER
                        // =================================================

                        String text =
                                candidate.path("content")
                                        .path("parts")
                                        .get(0)
                                        .path("text")
                                        .asText("");

                        return Mono.just(text);

                    } catch (Exception e) {

                        return Mono.just(
                                "Failed to process response.");
                    }
                });
    }

    // =========================================================
    // GEMINI CALL
    // =========================================================

    private Mono<String> callGemini(
            List<Map<String, Object>> messages) {

        Map<String, Object> request = Map.of(

                "contents", messages,

                "tools", List.of(
                        Map.of(
                                "functionDeclarations",
                                List.of(

                                        Map.of(
                                                "name", "search_policy",
                                                "description",
                                                "Search company policies relevant to the user query",
                                                "parameters",
                                                Map.of(
                                                        "type", "OBJECT",
                                                        "properties",
                                                        Map.of(
                                                                "query",
                                                                Map.of(
                                                                        "type",
                                                                        "STRING"
                                                                )
                                                        ),
                                                        "required",
                                                        List.of("query")
                                                )
                                        ),

                                        Map.of(
                                                "name", "search_clauses",
                                                "description",
                                                "Search policy clauses inside a policy",
                                                "parameters",
                                                Map.of(
                                                        "type", "OBJECT",
                                                        "properties",
                                                        Map.of(
                                                                "query",
                                                                Map.of(
                                                                        "type",
                                                                        "STRING"
                                                                ),
                                                                "policyTitle",
                                                                Map.of(
                                                                        "type",
                                                                        "STRING"
                                                                )
                                                        ),
                                                        "required",
                                                        List.of(
                                                                "query",
                                                                "policyTitle"
                                                        )
                                                )
                                        )
                                )
                        )
                ),

                "systemInstruction",
                Map.of(
                        "parts",
                        List.of(
                                Map.of(
                                        "text",
                                        """
                                        You are an enterprise HR policy assistant.

                                        RULE: For EVERY user question — including follow-up questions — you MUST call search_policy first.
                                        You may NOT answer from conversation history alone.
                                        Even if the topic was discussed before, search again so you always use fresh retrieved data.

                                        After search_policy, call search_clauses if the user needs specific policy text or clause details.

                                        Never invent or assume policy information.
                                        Use only data returned by the tools.
                                        If a tool returns no results, say so clearly.
                                        """
                                )
                        )
                )
        );

        return geminiWebClient.post()
                .uri("/v1beta/models/{m}:generateContent?key={k}",
                        geminiModel,
                        geminiApiKey)
                .bodyValue(request)
                .retrieve()
                .bodyToMono(String.class)
                .doOnError(WebClientResponseException.class,
                        ex -> log.error("Gemini API error: {} {} — body: {}",
                                ex.getStatusCode().value(),
                                ex.getStatusText(),
                                ex.getResponseBodyAsString()))
                .retryWhen(Retry.backoff(4, Duration.ofSeconds(1))
                        .maxBackoff(Duration.ofSeconds(8))
                        .filter(ex -> ex instanceof WebClientResponseException wcEx
                                && (wcEx.getStatusCode().value() == 503
                                    || wcEx.getStatusCode().value() == 429))
                        .doBeforeRetry(signal -> log.warn(
                                "Gemini transient error — retry #{} after backoff ({})",
                                signal.totalRetries() + 1,
                                signal.failure().getMessage())));
    }

    // =========================================================
    // TOOL EXECUTION
    // =========================================================

    private Mono<String> executeTool(
            String toolName,
            JsonNode args,
            String tenant) {

        switch (toolName) {

            case "search_policy":

                String query =
                        args.path("query").asText();

                return hybridSearchService
                        .searchPolicy(query, tenant)
                        .map(policy -> {
                            if (policy != null && !policy.isEmpty()) {
                                lastPolicies.add(policy);
                            }
                            try {
                                return objectMapper.writeValueAsString(policy);
                            } catch (Exception e) {
                                return "{}";
                            }
                        });

            case "search_clauses":

                String clauseQuery =
                        args.path("query").asText();

                String policyTitle =
                        args.path("policyTitle").asText();

                return hybridSearchService
                        .searchChunkByPolicyRef(
                                clauseQuery,
                                policyTitle,
                                tenant
                        )
                        .collectList()
                        .map(chunks -> {
                            lastChunks.addAll(chunks);
                            try {
                                return objectMapper
                                        .writeValueAsString(chunks);

                            } catch (Exception e) {
                                return "[]";
                            }
                        });

            default:

                return Mono.just("Unknown tool");
        }
    }

    // =========================================================
    // MESSAGE BUILDERS
    // =========================================================

    private Map<String, Object> userMessage(String text) {

        return Map.of(
                "role", "user",
                "parts", List.of(
                        Map.of("text", text)
                )
        );
    }

    private Map<String, Object> modelFunctionCall(
            String functionName,
            JsonNode args) {

        return Map.of(
                "role", "model",
                "parts", List.of(
                        Map.of(
                                "functionCall",
                                Map.of(
                                        "name", functionName,
                                        "args", args
                                )
                        )
                )
        );
    }

    private Map<String, Object> toolResponse(
            String functionName,
            String response) {

        return Map.of(
                "role", "function",
                "parts", List.of(
                        Map.of(
                                "functionResponse",
                                Map.of(
                                        "name", functionName,
                                        "response",
                                        Map.of(
                                                "content", response
                                        )
                                )
                        )
                )
        );
    }
}
