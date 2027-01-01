package com.portfolio.commerce.app.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;

public class CustomerServiceChatRequest {

    @NotBlank
    @jakarta.validation.constraints.Size(max = 4000)
    private String message;

    @jakarta.validation.constraints.Size(max = 200)
    private String sessionId;

    @Valid
    private CustomerServicePageContextRequest pageContext;

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }

    public String getSessionId() {
        return sessionId;
    }

    public void setSessionId(String sessionId) {
        this.sessionId = sessionId;
    }

    public CustomerServicePageContextRequest getPageContext() {
        return pageContext;
    }

    public void setPageContext(CustomerServicePageContextRequest pageContext) {
        this.pageContext = pageContext;
    }
}
