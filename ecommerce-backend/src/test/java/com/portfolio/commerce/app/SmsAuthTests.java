package com.portfolio.commerce.app;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.portfolio.commerce.app.repository.*;
import com.portfolio.commerce.app.service.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.http.MediaType;
import java.util.Map;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SmsAuthTests {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired SmsStateRepository states;
    @Autowired SmsLoginService sms;
    @Autowired AppAccountRepository accounts;
    @MockBean AliyunSmsGateway gateway;
    @BeforeEach void prepare() {
        states.deleteAll(); sms.initialize();
        when(gateway.available()).thenReturn(true);
        when(gateway.verify(anyString(), anyString(), anyString(), anyString()))
            .thenAnswer(invocation -> "123456".equals(invocation.getArgument(3)));
    }
    String body(Object value) throws Exception { return json.writeValueAsString(value); }
    MockHttpSession passwordLogin(String name) throws Exception {
        return (MockHttpSession) mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
            .content(body(Map.of("username", name, "password", "test-only-user-54"))))
            .andExpect(status().isOk()).andReturn().getRequest().getSession();
    }
    String send(MockHttpSession session, String phone, String purpose) throws Exception {
        String path = purpose.equals("login") ? "/api/auth/sms/send" : "/api/shop/profile/mobile/send";
        String result = mvc.perform(post(path).session(session).contentType(MediaType.APPLICATION_JSON)
            .content(body(Map.of("mobile", phone, "purpose", purpose))))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.retryAfter").value(60))
            .andReturn().getResponse().getContentAsString();
        return json.readTree(result).path("data").path("challengeId").asText();
    }
    Map<String, String> proof(String id, String code) { return Map.of("challengeId", id, "code", code); }
    @Test void newPhoneRegistersOnceAndCreatesSession() throws Exception {
        var session = new MockHttpSession();
        String before = session.getId(), id = send(session, "13900000001", "login");
        mvc.perform(post("/api/auth/sms/login").session(session).contentType(MediaType.APPLICATION_JSON).content(body(proof(id,"123456"))))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.verifiedMobile").value("13900000001"));
        assertNotEquals(before, session.getId());
        mvc.perform(get("/api/auth/me").session(session)).andExpect(status().isOk());
        mvc.perform(get("/api/shop/balance").session(session)).andExpect(status().isOk());
        mvc.perform(post("/api/auth/sms/login").session(session).contentType(MediaType.APPLICATION_JSON).content(body(proof(id,"123456"))))
            .andExpect(status().isBadRequest());
        assertTrue(states.findById(id).orElseThrow().used);
    }
    @Test void wrongCodesExpireAndCannotMoveBetweenBrowsers() throws Exception {
        var session = new MockHttpSession();
        String id = send(session, "13900000002", "login");
        mvc.perform(post("/api/auth/sms/login").session(new MockHttpSession()).contentType(MediaType.APPLICATION_JSON).content(body(proof(id,"123456"))))
            .andExpect(status().isBadRequest());
        for (int i = 0; i < 5; i++) {
            mvc.perform(post("/api/auth/sms/login").session(session).contentType(MediaType.APPLICATION_JSON).content(body(proof(id,"999999"))))
                .andExpect(status().isBadRequest());
        }
        mvc.perform(post("/api/auth/sms/login").session(session).contentType(MediaType.APPLICATION_JSON).content(body(proof(id,"123456"))))
            .andExpect(status().isBadRequest());
        verify(gateway, times(5)).verify(anyString(), anyString(), anyString(), anyString());
    }
    @Test void expiredCodeAndDisabledProviderFailClosed() throws Exception {
        var session = new MockHttpSession();
        String id = send(session, "13900000003", "login");
        var state = states.findById(id).orElseThrow(); state.expiresAt = 1; states.saveAndFlush(state);
        mvc.perform(post("/api/auth/sms/login").session(session).contentType(MediaType.APPLICATION_JSON).content(body(proof(id,"123456"))))
            .andExpect(status().isBadRequest());
        when(gateway.available()).thenReturn(false);
        mvc.perform(post("/api/auth/sms/send").session(session).contentType(MediaType.APPLICATION_JSON).content(body(Map.of("mobile","13900000004"))))
            .andExpect(status().isServiceUnavailable());
    }
    @Test void phoneAndIpLimitsPersistAndProviderFailureDoesNotAuthenticate() throws Exception {
        var session = new MockHttpSession();
        send(session, "13900000005", "login");
        mvc.perform(post("/api/auth/sms/send").session(new MockHttpSession()).contentType(MediaType.APPLICATION_JSON).content(body(Map.of("mobile","13900000005"))))
            .andExpect(status().isTooManyRequests());
        doThrow(new BusinessException(org.springframework.http.HttpStatus.BAD_GATEWAY,"SMS_PROVIDER_FAILED","服务不可用"))
            .when(gateway).send(eq("13900000006"),anyString(),anyString());
        mvc.perform(post("/api/auth/sms/send").session(session).contentType(MediaType.APPLICATION_JSON).content(body(Map.of("mobile","13900000006"))))
            .andExpect(status().isBadGateway());
        assertEquals(1, states.findById("minute:13900000006").orElseThrow().attempts);
        var quota = states.findById("ip:127.0.0.1").orElseThrow(); quota.attempts = 20; states.saveAndFlush(quota);
        mvc.perform(post("/api/auth/sms/send").session(session).contentType(MediaType.APPLICATION_JSON).content(body(Map.of("mobile","13900000007"))))
            .andExpect(status().isTooManyRequests());
        mvc.perform(get("/api/auth/me").session(session)).andExpect(status().isUnauthorized());
    }
    @Test void bindKeepsExistingAccountAndContactEditsCannotChangeLoginPhone() throws Exception {
        var session = passwordLogin("zhangsan");
        String id = send(session, "13900000008", "bind");
        mvc.perform(post("/api/auth/sms/login").session(session).contentType(MediaType.APPLICATION_JSON).content(body(proof(id,"123456"))))
            .andExpect(status().isBadRequest());
        mvc.perform(post("/api/shop/profile/mobile/bind").session(session).contentType(MediaType.APPLICATION_JSON)
            .content(body(Map.of("proof",proof(id,"123456")))))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.userId").value("U1001"));
        mvc.perform(put("/api/shop/profile").session(session).contentType(MediaType.APPLICATION_JSON)
            .content(body(Map.of("nickname","张三","mobile","13900000009"))))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.verifiedMobile").value("13900000008"));
        states.deleteAll(); sms.initialize();
        var fresh = new MockHttpSession();
        String login = send(fresh,"13900000008","login");
        mvc.perform(post("/api/auth/sms/login").session(fresh).contentType(MediaType.APPLICATION_JSON).content(body(proof(login,"123456"))))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.userId").value("U1001"));
        // Restoring only the fixture's login binding keeps tests independent.
        var a = accounts.findByUserId("U1001").orElseThrow(); a.bindMobile(null); accounts.saveAndFlush(a);
    }
    @Test void changingBindingRequiresOldPhoneAndCannotStealAnotherAccount() throws Exception {
        var a = accounts.findByUsername("lisi").orElseThrow(); a.bindMobile("13900000010"); accounts.saveAndFlush(a);
        var other = accounts.findByUsername("wangwu").orElseThrow(); other.bindMobile("13900000011"); accounts.saveAndFlush(other);
        var session = passwordLogin("lisi");
        String newId = send(session,"13900000012","bind");
        mvc.perform(post("/api/shop/profile/mobile/bind").session(session).contentType(MediaType.APPLICATION_JSON)
            .content(body(Map.of("proof",proof(newId,"123456")))))
            .andExpect(status().isBadRequest());
        assertEquals("13900000010", accounts.findByUsername("lisi").orElseThrow().getVerifiedMobile());
        states.deleteAll(); sms.initialize();
        String old = send(session,"", "old"), occupied = send(session,"13900000011", "bind");
        mvc.perform(post("/api/shop/profile/mobile/bind").session(session).contentType(MediaType.APPLICATION_JSON)
            .content(body(Map.of("proof",proof(occupied,"123456"),"oldProof",proof(old,"123456")))))
            .andExpect(status().isConflict());
        states.deleteAll(); sms.initialize();
        old = send(session,"", "old"); newId = send(session,"13900000012", "bind");
        mvc.perform(post("/api/shop/profile/mobile/bind").session(session).contentType(MediaType.APPLICATION_JSON)
            .content(body(Map.of("proof",proof(newId,"123456"),"oldProof",proof(old,"123456")))))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.verifiedMobile").value("13900000012"));
        a = accounts.findByUsername("lisi").orElseThrow(); a.bindMobile(null); accounts.saveAndFlush(a);
        other = accounts.findByUsername("wangwu").orElseThrow(); other.bindMobile(null); accounts.saveAndFlush(other);
    }
    @Test void unverifiedContactDoesNotGrantAccessToExistingUserAndBindingRequiresLogin() throws Exception {
        var session = passwordLogin("zhangsan");
        mvc.perform(put("/api/shop/profile").session(session).contentType(MediaType.APPLICATION_JSON)
            .content(body(Map.of("nickname","张三","mobile","13900000013")))).andExpect(status().isOk());
        var anonymous = new MockHttpSession();
        String id = send(anonymous,"13900000013","login");
        mvc.perform(post("/api/auth/sms/login").session(anonymous).contentType(MediaType.APPLICATION_JSON).content(body(proof(id,"123456"))))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.userId").value(org.hamcrest.Matchers.not("U1001")));
        mvc.perform(post("/api/shop/profile/mobile/send").contentType(MediaType.APPLICATION_JSON)
            .content(body(Map.of("mobile","13900000014")))).andExpect(status().isUnauthorized());
    }
}
