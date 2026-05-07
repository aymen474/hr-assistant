package com.etam.policysearch.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;


@JsonInclude(JsonInclude.Include.NON_NULL)
public class PolicyDTO {
    private String title;
    private String content;
    private String category;
    private String subcategory;
    private String department;
    private List<String> relatedPolicies;
    private Double score;
    private String explainScore;
    private String sourceFile;
    private Integer pageNumber;


    public String getExplainScore() { return explainScore; }
    public void setExplainScore(String explainScore) { this.explainScore = explainScore; }

    public String getSourceFile() { return sourceFile; }
    public void setSourceFile(String sourceFile) { this.sourceFile = sourceFile; }

    public Integer getPageNumber() { return pageNumber; }
    public void setPageNumber(Integer pageNumber) { this.pageNumber = pageNumber; }

    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }

    public String getContent() { return content; }
    public void setContent(String content) { this.content = content; }

    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }

    public String getSubcategory() { return subcategory; }
    public void setSubcategory(String subcategory) { this.subcategory = subcategory; }

    public String getDepartment() { return department; }
    public void setDepartment(String department) { this.department = department; }

    public List<String> getRelatedPolicies() { return relatedPolicies; }
    public void setRelatedPolicies(List<String> relatedPolicies) { this.relatedPolicies = relatedPolicies; }

    public Double getScore() { return score; }
    public void setScore(Double score) { this.score = score; }
}