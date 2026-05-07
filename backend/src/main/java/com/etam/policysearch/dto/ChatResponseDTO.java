package com.etam.policysearch.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;

@JsonInclude(JsonInclude.Include.NON_NULL)
public class ChatResponseDTO {
    private String question;
    private String answer;
    private List<PolicyDTO> sourcePolicies;
    private List<String> policySources;
    private List<Double> scores;

    public String getQuestion() { return question; }
    public void setQuestion(String question) { this.question = question; }

    public String getAnswer() { return answer; }
    public void setAnswer(String answer) { this.answer = answer; }

    public List<PolicyDTO> getSourcePolicies() { return sourcePolicies; }
    public void setSourcePolicies(List<PolicyDTO> sourcePolicies) { this.sourcePolicies = sourcePolicies; }

    public List<String> getPolicySources() { return policySources; }
    public void setPolicySources(List<String> policySources) { this.policySources = policySources; }

    public List<Double> getScores() { return scores; }
    public void setScores(List<Double> scores) { this.scores = scores; }
}
