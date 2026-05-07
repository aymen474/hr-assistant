package com.etam.policysearch.dto;

public record ChunkSearchResult(
    String id,
    String documentTitle,
    String sourceFile,
    int    chunkIndex,
    int    pageNumber,
    String content,
    double score
) {
    public static ChunkSearchResult empty() {
        return new ChunkSearchResult("", "", "", 0, 0, "", 0.0);
    }

    public boolean isEmpty() {
        return id == null || id.isBlank();
    }
}
