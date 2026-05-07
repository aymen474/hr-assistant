package com.etam.policysearch;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class PdfIngestionService {

    private final WeaviateChunkService weaviateChunkService;
    private final PolicyService        policyService;
    private final WebClient            geminiWebClient;
    private final ObjectMapper         objectMapper = new ObjectMapper();

    @Value("${pdf.upload.dir}")
    private String pdfUploadDir;

    @Value("${rag.chunk.max-chars:1800}")
    private int maxChunkChars;

    @Value("${rag.chunk.overlap-paragraphs:1}")
    private int overlapParagraphs;

    @Value("${gemini.api-key}")
    private String geminiApiKey;

    @Value("${gemini.model:gemini-2.5-pro}")
    private String geminiModel;

    public PdfIngestionService(WeaviateChunkService weaviateChunkService,
                               PolicyService policyService,
                               @Qualifier("geminiWebClient") WebClient geminiWebClient) {
        this.weaviateChunkService = weaviateChunkService;
        this.policyService        = policyService;
        this.geminiWebClient      = geminiWebClient;
    }

    // ── Internal data containers ─────────────────────────────────────────────

    private record PageText(int page, String text) {}
    private record Para(int page, String text) {}
    private record ChunkMeta(String content, int pageNumber) {}

    // ── Entry point ──────────────────────────────────────────────────────────

    public Mono<Map<String, Integer>> ingestPdfs() {
        File   dir   = new File(pdfUploadDir);
        File[] files = dir.listFiles((d, name) -> name.toLowerCase().endsWith(".pdf"));

        if (files == null || files.length == 0) {
            return Mono.just(summary(0, 0, 0));
        }

        return Flux.fromArray(files)
            .concatMap(file ->
                policyService.checkStatus(file.getName(), "global")
                    .flatMap(status -> {
                        if (status.isComplete()) {
                            System.out.println("Skipping complete: " + file.getName());
                            return Mono.just(0);
                        }
                        if (status.needsSummaryPatch()) {
                            System.out.println("Patching missing summary: " + file.getName());
                            return patchSummaryOnly(file, status.id(), "global");
                        }
                        // MISSING or NEEDS_CHUNKS
                        return ingestPdf(file, "global");
                    })
                    .onErrorResume(err -> {
                        System.out.println("Error processing " + file.getName() + ": " + err.getMessage());
                        return Mono.just(0);
                    })
            )
            .collectList()
            .flatMap(chunkCounts -> {
                int insertedChunks = chunkCounts.stream().mapToInt(Integer::intValue).sum();
                int processedFiles = (int) chunkCounts.stream().filter(c -> c > 0).count();
                int skippedFiles   = files.length - processedFiles;

                return policyService.computeSimilarPoliciesForAll("global")
                    .thenReturn(summary(processedFiles, skippedFiles, insertedChunks));
            });
    }

    // ── Per-file pipeline ────────────────────────────────────────────────────

    private Mono<Integer> ingestPdf(File file, String tenant) {
        return extractTextByPage(file)
            .flatMap(pages -> {
                String fullText = fullText(pages);
                String cleaned  = cleanText(fullText);
                String title    = extractTitle(cleaned, file);
                String first3k  = cleaned.length() > 3000 ? cleaned.substring(0, 3000) : cleaned;

                List<ChunkMeta> chunks = chunkByParagraphsWithPages(pages);

                System.out.println("Extracted " + cleaned.length() + " characters from " + file.getName());
                System.out.println("Prepared "  + chunks.size()    + " chunks from "     + file.getName());

                if (chunks.isEmpty()) {
                    System.out.println("Skipped " + file.getName() + ": no usable text chunks.");
                    return Mono.just(0);
                }

                return generateSummary(first3k, file.getName())
                    .flatMap(summary ->
                        policyService.createPolicy(title, file.getName(), tenant, summary)
                            .flatMap(policyId ->
                                weaviateChunkService.deleteChunksForSource(file.getName(), tenant)
                                    .thenMany(Flux.range(0, chunks.size())
                                        .concatMap(index -> {
                                            ChunkMeta chunk = chunks.get(index);
                                            return weaviateChunkService.storeChunk(
                                                    title, file.getName(), index,
                                                    chunk.content(), chunk.pageNumber(), tenant
                                                )
                                                .flatMap(chunkId ->
                                                    policyService.linkChunkToPolicy(policyId, chunkId, tenant)
                                                        .thenReturn(chunkId)
                                                )
                                                .doOnSuccess(id -> System.out.println(
                                                    "Stored chunk " + (index + 1) + "/" + chunks.size()
                                                        + " (page " + chunk.pageNumber() + ") for " + file.getName()))
                                                .doOnError(e -> System.out.println(
                                                    "Failed chunk " + (index + 1) + ": " + e.getMessage()));
                                        }))
                                    .count()
                                    .map(Long::intValue)
                                    .doOnNext(n -> System.out.println("Indexed " + n + " chunks from " + file.getName()))
                            )
                    );
            });
    }

    // ── Summary-only patch (policy exists, no summary stored) ────────────────

    private Mono<Integer> patchSummaryOnly(File file, String policyId, String tenant) {
        return extractTextByPage(file)
            .flatMap(pages -> {
                String cleaned = cleanText(fullText(pages));
                String first3k = cleaned.length() > 3000 ? cleaned.substring(0, 3000) : cleaned;
                return generateSummary(first3k, file.getName())
                    .flatMap(summary -> policyService.patchSummary(policyId, summary, tenant))
                    .doOnSuccess(v -> System.out.println("Patched summary for: " + file.getName()))
                    .doOnError(e  -> System.out.println("Patch failed for: "    + file.getName()))
                    .thenReturn(0)
                    .onErrorReturn(0);
            })
            .onErrorResume(e -> {
                System.out.println("Failed to patch summary for " + file.getName() + ": " + e.getMessage());
                return Mono.just(0);
            });
    }

    // ── LLM summary generation ────────────────────────────────────────────────

    /**
     * Sends the first 3000 chars to Gemini and returns a 2-4 sentence summary.
     * Falls back to the first 500 chars of raw text if Gemini is unavailable.
     * Called exactly once per new policy — subsequent runs skip via checkStatus().
     */
    private Mono<String> generateSummary(String first3000, String filename) {
        String prompt = "You are a policy analyst. Summarize the following policy document in 2-4 sentences.\n"
            + "Cover: its purpose, who it applies to, and the key rules or requirements.\n"
            + "Respond with the summary only — no headers, labels, or extra formatting.\n\n"
            + "POLICY:\n" + first3000;

        Map<String, Object> request = Map.of(
            "contents", List.of(Map.of(
                "role",  "user",
                "parts", List.of(Map.of("text", prompt))
            ))
        );

        return geminiWebClient.post()
            .uri("/v1beta/models/{m}:generateContent?key={k}", geminiModel, geminiApiKey)
            .bodyValue(request)
            .retrieve()
            .bodyToMono(String.class)
            .map(raw -> {
                try {
                    JsonNode root = objectMapper.readTree(raw);
                    String text = root.path("candidates").path(0)
                        .path("content").path("parts").path(0)
                        .path("text").asText("").trim();
                    if (!text.isEmpty()) {
                        System.out.println("Generated summary for: " + filename);
                        return text;
                    }
                } catch (Exception ignored) {}
                return fallbackSummary(first3000);
            })
            .onErrorResume(e -> {
                System.out.println("Gemini summary failed for " + filename + ": " + e.getMessage());
                return Mono.just(fallbackSummary(first3000));
            });
    }

    private String fallbackSummary(String first3000) {
        return first3000.length() > 500 ? first3000.substring(0, 500) : first3000;
    }

    // ── PDF extraction ────────────────────────────────────────────────────────

    private Mono<List<PageText>> extractTextByPage(File file) {
        return Mono.fromCallable(() -> {
            byte[] bytes = Files.readAllBytes(file.toPath());
            try (PDDocument doc = Loader.loadPDF(bytes)) {
                PDFTextStripper stripper = new PDFTextStripper();
                List<PageText> pages = new ArrayList<>();
                for (int p = 1; p <= doc.getNumberOfPages(); p++) {
                    stripper.setStartPage(p);
                    stripper.setEndPage(p);
                    String text = stripper.getText(doc);
                    if (text != null && !text.isBlank()) {
                        pages.add(new PageText(p, text));
                    }
                }
                return pages;
            }
        }).subscribeOn(Schedulers.boundedElastic());
    }

    private String fullText(List<PageText> pages) {
        return pages.stream()
            .map(PageText::text)
            .collect(Collectors.joining("\n"));
    }

    private String cleanText(String text) {
        if (text == null) return "";
        return text
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .replaceAll("[ \\t]+", " ")
            .replaceAll("\\n{3,}", "\n\n")
            .trim();
    }

    private String extractTitle(String text, File file) {
        for (String line : text.split("\\n")) {
            String t = line.trim();
            if (!t.isBlank()) return t.length() > 200 ? t.substring(0, 200) : t;
        }
        String name = file.getName();
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    // ── Page-aware paragraph chunking ────────────────────────────────────────

    private List<ChunkMeta> chunkByParagraphsWithPages(List<PageText> pages) {
        // Flatten all pages into paragraphs, each tagged with its source page
        List<Para> allParas = new ArrayList<>();
        for (PageText pt : pages) {
            String cleaned = cleanText(pt.text());
            for (String p : cleaned.split("\\n\\s*\\n")) {
                String text = p.replaceAll("\\s+", " ").trim();
                if (text.length() >= 40) {
                    allParas.add(new Para(pt.page(), text));
                }
            }
        }

        List<ChunkMeta> chunks       = new ArrayList<>();
        List<Para>      current      = new ArrayList<>();
        int             currentLength = 0;

        for (Para para : allParas) {
            int nextLength = currentLength + para.text().length() + 2;
            if (!current.isEmpty() && nextLength > maxChunkChars) {
                chunks.add(flush(current));
                current       = overlapTail(current);
                currentLength = current.stream().mapToInt(p -> p.text().length()).sum()
                                + Math.max(0, current.size() - 1) * 2;
            }

            if (para.text().length() > maxChunkChars) {
                if (!current.isEmpty()) {
                    chunks.add(flush(current));
                    current       = new ArrayList<>();
                    currentLength = 0;
                }
                chunks.addAll(splitLongPara(para));
                continue;
            }

            current.add(para);
            currentLength += para.text().length() + 2;
        }

        if (!current.isEmpty()) chunks.add(flush(current));
        return chunks;
    }

    private ChunkMeta flush(List<Para> paras) {
        String content = paras.stream().map(Para::text).collect(Collectors.joining("\n\n"));
        int    page    = paras.get(0).page();
        return new ChunkMeta(content, page);
    }

    private List<Para> overlapTail(List<Para> current) {
        if (overlapParagraphs <= 0 || current.isEmpty()) return new ArrayList<>();
        int from = Math.max(0, current.size() - overlapParagraphs);
        return new ArrayList<>(current.subList(from, current.size()));
    }

    private List<ChunkMeta> splitLongPara(Para para) {
        List<ChunkMeta> parts = new ArrayList<>();
        String text = para.text();
        for (int start = 0; start < text.length(); start += maxChunkChars) {
            int end = Math.min(start + maxChunkChars, text.length());
            parts.add(new ChunkMeta(text.substring(start, end).trim(), para.page()));
        }
        return parts;
    }

    // ── Helpers ──────────────────────────────────────────────────────────────

    private Map<String, Integer> summary(int processedFiles, int skippedFiles, int insertedChunks) {
        Map<String, Integer> s = new HashMap<>();
        s.put("processedFiles", processedFiles);
        s.put("skippedFiles",   skippedFiles);
        s.put("insertedChunks", insertedChunks);
        return s;
    }
}
