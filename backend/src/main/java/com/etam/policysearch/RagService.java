package com.etam.policysearch;

import com.etam.policysearch.dto.ChatRequestDTO;
import com.etam.policysearch.dto.ChatResponseDTO;
import com.etam.policysearch.dto.PolicyDTO;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class RagService {

    private final HuggingFaceEmbeddingService embeddingService;
    private final WebClient weaviateWebClient;
    private final WebClient huggingFaceInferenceClient;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Value("${huggingface.inference.model}")
    private String inferenceModel;

    @Value("${rag.retrieval.limit:6}")
    private int retrievalLimit;

    public RagService(HuggingFaceEmbeddingService embeddingService,
                      @Qualifier("weaviateWebClient") WebClient weaviateWebClient,
                      @Qualifier("huggingFaceInferenceClient") WebClient huggingFaceInferenceClient) {
        this.embeddingService = embeddingService;
        this.weaviateWebClient = weaviateWebClient;
        this.huggingFaceInferenceClient = huggingFaceInferenceClient;
    }

    public Mono<ChatResponseDTO> chat(ChatRequestDTO request) {
        String tenant = request.getTenant() == null || request.getTenant().isBlank()
            ? "global"
            : request.getTenant();

        return embeddingService.embed(request.getQuestion())
            .flatMap(vector -> searchChunks(vector, tenant))
            .flatMap(chunks -> answerFromChunks(request, chunks));
    }

    private Mono<List<RetrievedChunk>> searchChunks(List<Double> vector, String tenant) {
        String graphql = """
            {
              Get {
                PolicyChunk(
                  tenant: "%s",
                  nearVector: { vector: %s },
                  limit: %d
                ) {
                  documentTitle
                  sourceFile
                  chunkIndex
                  content
                  _additional { distance certainty }
                }
              }
            }
            """.formatted(escapeGraphql(tenant), toGraphqlVector(vector), retrievalLimit);

        return weaviateWebClient.post()
            .uri("/v1/graphql")
            .bodyValue(Map.of("query", graphql))
            .retrieve()
            .bodyToMono(String.class)
            .map(this::mapChunks);
    }

    private Mono<ChatResponseDTO> answerFromChunks(ChatRequestDTO request, List<RetrievedChunk> chunks) {
        if (chunks.isEmpty()) {
            ChatResponseDTO empty = new ChatResponseDTO();
            empty.setQuestion(request.getQuestion());
            empty.setAnswer("I could not find relevant indexed policy content for that question.");
            empty.setSourcePolicies(List.of());
            empty.setPolicySources(List.of());
            empty.setScores(List.of());
            return Mono.just(empty);
        }

        String context = chunks.stream()
            .map(chunk -> "Source: " + chunk.documentTitle()
                + " (" + chunk.sourceFile() + ", chunk " + chunk.chunkIndex() + ")\n"
                + chunk.content())
            .collect(Collectors.joining("\n\n---\n\n"));

        String prompt = """
            Answer the user's question using only the retrieved policy context.
            If the answer is not present in the context, say that the indexed policy documents do not contain enough information.
            Keep the answer concise and cite the relevant policy source names.

            Retrieved policy context:
            %s

            Question: %s
            """.formatted(context, request.getQuestion());

        return huggingFaceInferenceClient.post()
            .uri("/models/" + inferenceModel)
            .bodyValue(Map.of("inputs", prompt, "options", Map.of("wait_for_model", true)))
            .retrieve()
            .bodyToMono(String.class)
            .map(response -> {
                ChatResponseDTO dto = new ChatResponseDTO();
                dto.setQuestion(request.getQuestion());
                dto.setAnswer(parseGeneratedText(response));
                dto.setSourcePolicies(toPolicyDtos(chunks));
                dto.setPolicySources(policySources(chunks));
                dto.setScores(chunks.stream().map(RetrievedChunk::score).collect(Collectors.toList()));
                return dto;
            });
    }

    private List<RetrievedChunk> mapChunks(String response) {
        List<RetrievedChunk> chunks = new ArrayList<>();
        try {
            JsonNode nodes = objectMapper.readTree(response).path("data").path("Get").path("PolicyChunk");
            for (JsonNode node : nodes) {
                double distance = node.path("_additional").path("distance").asDouble(1.0);
                double score = Math.round((1.0 - distance) * 1000.0) / 1000.0;
                chunks.add(new RetrievedChunk(
                    node.path("documentTitle").asText("Untitled document"),
                    node.path("sourceFile").asText("unknown"),
                    node.path("chunkIndex").asInt(0),
                    node.path("content").asText(""),
                    score
                ));
            }
        } catch (Exception e) {
            return List.of();
        }
        return chunks;
    }

    private List<PolicyDTO> toPolicyDtos(List<RetrievedChunk> chunks) {
        return chunks.stream()
            .map(chunk -> {
                PolicyDTO dto = new PolicyDTO();
                dto.setTitle(chunk.documentTitle());
                dto.setContent(chunk.content());
                dto.setScore(chunk.score());
                return dto;
            })
            .collect(Collectors.toList());
    }

    private List<String> policySources(List<RetrievedChunk> chunks) {
        Set<String> sources = new LinkedHashSet<>();
        for (RetrievedChunk chunk : chunks) {
            sources.add(chunk.documentTitle() + " (" + chunk.sourceFile() + ")");
        }
        return new ArrayList<>(sources);
    }

    private String parseGeneratedText(String response) {
        try {
            JsonNode root = objectMapper.readTree(response);
            if (root.isArray() && root.size() > 0) {
                return root.get(0).path("generated_text").asText("No answer generated.");
            }
            return root.path("generated_text").asText("No answer generated.");
        } catch (Exception e) {
            return "Unable to generate answer.";
        }
    }

    private String toGraphqlVector(List<Double> vector) {
        return vector.stream()
            .map(value -> Double.toString(value))
            .collect(Collectors.joining(", ", "[", "]"));
    }

    private String escapeGraphql(String value) {
        return value == null ? "" : value.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private record RetrievedChunk(
        String documentTitle,
        String sourceFile,
        int chunkIndex,
        String content,
        Double score
    ) {
    }
}
