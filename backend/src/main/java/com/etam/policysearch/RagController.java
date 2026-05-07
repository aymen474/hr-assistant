package com.etam.policysearch;

import com.etam.policysearch.dto.ChatRequestDTO;
import com.etam.policysearch.dto.ChatResponseDTO;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

@RestController
@RequestMapping("/api")
public class RagController {

    @Autowired
    private RagService ragService;

    @Autowired
    private GeminiAgentService geminiAgentService;

    /** Legacy HuggingFace RAG — kept for backward compatibility. */
    @PostMapping("/chat")
    public Mono<ChatResponseDTO> chat(@RequestBody ChatRequestDTO request) {
        return ragService.chat(request);
    }

    /**
     * Gemini agent with 3 tools:
     *   Tool 1 — searchPolicies    (hybrid BM25+vector, policy level)
     *   Tool 2 — searchClauses     (hybrid BM25+vector, clause level)
     *   Tool 3 — checkDeduplication
     */
    @PostMapping("/agent/chat")
    public Mono<ChatResponseDTO> agentChat(@RequestBody ChatRequestDTO request) {
        String tenant = (request.getTenant() == null || request.getTenant().isBlank())
            ? "global"
            : request.getTenant();
        return geminiAgentService.chat(request.getQuestion(), tenant, request.getHistory());
    }
}
