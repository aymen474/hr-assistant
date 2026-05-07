package com.etam.policysearch.dto;

public record PolicySearchResult(
    String id,
    String title,
    String sourceFile,
    String category,
    String department,
    String country,
    String summary,
    double score
) {
    public static PolicySearchResult empty() {
        return new PolicySearchResult("", "", "", "", "", "", "", 0.0);
    }

    public boolean isEmpty() {
        return id == null || id.isBlank();
    }
}
