package com.etam.policysearch.dto;

public class EscalationRequest {
    private String question;
    private String userEmail;

    public String getQuestion() { return question; }
    public void setQuestion(String question) { this.question = question; }

    public String getUserEmail() { return userEmail; }
    public void setUserEmail(String userEmail) { this.userEmail = userEmail; }
}
