package com.portfolio.commerce.app.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.portfolio.commerce.app.dto.AgentChatRequest;
import com.portfolio.commerce.app.dto.AgentResumeRequest;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

@Service
public class RestCustomerServiceAgentClient implements CustomerServiceAgentClient {

    private final RestClient customerServiceAgentRestClient;

    public RestCustomerServiceAgentClient(RestClient customerServiceAgentRestClient) {
        this.customerServiceAgentRestClient = customerServiceAgentRestClient;
    }

    @Override
    public JsonNode chat(AgentChatRequest request) {
        return customerServiceAgentRestClient.post()
            .uri("/chat")
            .header("X-Agent-User-Id", request.getRuntimeUserId())
            .body(request)
            .retrieve()
            .body(JsonNode.class);
    }

    @Override
    public JsonNode resume(AgentResumeRequest request) {
        return customerServiceAgentRestClient.post()
            .uri("/chat/resume")
            .header("X-Agent-User-Id", request.getRuntimeUserId())
            .body(request)
            .retrieve()
            .body(JsonNode.class);
    }
}
