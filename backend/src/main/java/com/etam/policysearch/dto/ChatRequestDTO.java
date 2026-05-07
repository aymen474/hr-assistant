package com.etam.policysearch.dto;

import java.util.List;

public class ChatRequestDTO {
    private String question;
    private String tenant;
    private String employeeId;
    private List<HistoryMessage> history;

    public String getQuestion() { return question; }
    public void setQuestion(String question) { this.question = question; }

    public String getTenant() { return tenant; }
    public void setTenant(String tenant) { this.tenant = tenant; }

    public String getEmployeeId() { return employeeId; }
    public void setEmployeeId(String employeeId) { this.employeeId = employeeId; }

    public List<HistoryMessage> getHistory() { return history; }
    public void setHistory(List<HistoryMessage> history) { this.history = history; }

    public record HistoryMessage(String role, String content) {}
}
