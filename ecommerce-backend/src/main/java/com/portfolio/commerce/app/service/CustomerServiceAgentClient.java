package com.portfolio.commerce.app.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.portfolio.commerce.app.dto.AgentChatRequest;
import com.portfolio.commerce.app.dto.AgentResumeRequest;

public interface CustomerServiceAgentClient {

    JsonNode chat(AgentChatRequest request);

    JsonNode resume(AgentResumeRequest request);
}
