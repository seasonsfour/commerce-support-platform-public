package com.portfolio.commerce.app;

import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

import com.portfolio.commerce.app.config.CustomerServiceAgentConfig;
import com.portfolio.commerce.app.config.CustomerServiceAgentProperties;
import com.portfolio.commerce.app.dto.AgentChatRequest;
import com.portfolio.commerce.app.dto.AgentResumeRequest;
import com.portfolio.commerce.app.service.RestCustomerServiceAgentClient;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class AgentClientAuthenticationTests {
    @Test
    void chatAndResumeForwardServiceCredentialsAndTrustedUser() {
        var properties = new CustomerServiceAgentProperties();
        properties.setBaseUrl("http://agent.test");
        properties.setAuthToken("test-service-token");
        var builder = RestClient.builder();
        // Configure first, then bind the mock transport to preserve the production headers.
        var configured = new CustomerServiceAgentConfig().customerServiceAgentRestClient(properties, builder);
        var mockedBuilder = configured.mutate();
        var server = MockRestServiceServer.bindTo(mockedBuilder).build();
        var client = new RestCustomerServiceAgentClient(mockedBuilder.build());
        server.expect(requestTo("http://agent.test/chat"))
            .andExpect(header("Authorization", "Bearer test-service-token"))
            .andExpect(header("X-Agent-User-Id", "U1"))
            .andExpect(jsonPath("$.runtime_user_id").value("U1"))
            .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));
        server.expect(requestTo("http://agent.test/chat/resume"))
            .andExpect(header("Authorization", "Bearer test-service-token"))
            .andExpect(header("X-Agent-User-Id", "U1"))
            .andExpect(jsonPath("$.runtime_user_id").value("U1"))
            .andExpect(jsonPath("$.reviewer_role").value("customer_confirmation"))
            .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));
        client.chat(new AgentChatRequest("s1", "U1", "User", "normal", "low", "hello", Map.of()));
        var resume = new AgentResumeRequest("s1", "w1", "r1", "approved", "confirmed");
        resume.setRuntimeUserId("U1");
        client.resume(resume);
        server.verify();
    }
}
