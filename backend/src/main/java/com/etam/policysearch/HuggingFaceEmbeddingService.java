package com.etam.policysearch;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
public class HuggingFaceEmbeddingService {

    private final WebClient huggingFaceInferenceClient;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Value("${huggingface.embedding.model:sentence-transformers/all-MiniLM-L6-v2}")
    private String embeddingModel;

    public HuggingFaceEmbeddingService(@Qualifier("huggingFaceInferenceClient") WebClient huggingFaceInferenceClient) {
        this.huggingFaceInferenceClient = huggingFaceInferenceClient;
    }

    public Mono<List<Double>> embed(String text) {
        Map<String, Object> body = new HashMap<>();
        body.put("inputs", text);
        body.put("options", Map.of("wait_for_model", true));

        return huggingFaceInferenceClient.post()
            .uri("/models/" + embeddingModel + "/pipeline/feature-extraction")
            .bodyValue(body)
            .retrieve()
            .onStatus(HttpStatusCode::isError, this::mapHuggingFaceError)
            .bodyToMono(String.class)
            .map(this::parseEmbedding);
    }

    private Mono<? extends Throwable> mapHuggingFaceError(ClientResponse response) {
        return response.bodyToMono(String.class)
            .defaultIfEmpty("")
            .map(body -> new IllegalStateException(
                "Hugging Face embedding failed with HTTP " + response.statusCode().value()
                    + (body.isBlank() ? "" : ": " + body)
            ));
    }

    private List<Double> parseEmbedding(String response) {
        try {
            JsonNode root = objectMapper.readTree(response);
            List<List<Double>> vectors = new ArrayList<>();
            collectVectors(root, vectors);

            if (vectors.isEmpty()) {
                throw new IllegalStateException("Hugging Face returned no embedding vector.");
            }
            if (vectors.size() == 1) {
                return vectors.get(0);
            }
            return average(vectors);
        } catch (Exception e) {
            throw new IllegalStateException("Unable to parse Hugging Face embedding response", e);
        }
    }

    private void collectVectors(JsonNode node, List<List<Double>> vectors) {
        if (!node.isArray() || node.isEmpty()) {
            return;
        }

        if (isNumericVector(node)) {
            List<Double> vector = new ArrayList<>();
            for (JsonNode value : node) {
                vector.add(value.asDouble());
            }
            vectors.add(vector);
            return;
        }

        for (JsonNode child : node) {
            collectVectors(child, vectors);
        }
    }

    private boolean isNumericVector(JsonNode node) {
        if (!node.isArray() || node.isEmpty()) {
            return false;
        }
        for (JsonNode child : node) {
            if (!child.isNumber()) {
                return false;
            }
        }
        return true;
    }

    private List<Double> average(List<List<Double>> vectors) {
        int dimensions = vectors.get(0).size();
        double[] totals = new double[dimensions];
        int count = 0;

        for (List<Double> vector : vectors) {
            if (vector.size() != dimensions) {
                continue;
            }
            for (int i = 0; i < dimensions; i++) {
                totals[i] += vector.get(i);
            }
            count++;
        }

        List<Double> averaged = new ArrayList<>();
        for (double total : totals) {
            averaged.add(total / Math.max(count, 1));
        }
        return averaged;
    }
}
