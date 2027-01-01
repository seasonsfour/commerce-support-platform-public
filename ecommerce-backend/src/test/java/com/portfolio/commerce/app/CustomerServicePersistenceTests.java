package com.portfolio.commerce.app;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.any;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.portfolio.commerce.app.repository.*;
import com.portfolio.commerce.app.service.*;
import com.portfolio.commerce.app.session.*;
import com.portfolio.commerce.app.dto.*;
import com.portfolio.commerce.app.security.AccountPrincipal;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties="spring.datasource.url=jdbc:h2:mem:cspersistence;MODE=MYSQL;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
@AutoConfigureMockMvc
class CustomerServicePersistenceTests {
    @Autowired CustomerServiceSessionStore store;
    @Autowired CustomerServiceSessionRepository sessions;
    @Autowired CustomerServiceMemoryRepository memories;
    @Autowired CustomerServiceMemoryService memory;
    @Autowired CustomerServiceHistoryService history;
    @Autowired CustomerServiceGatewayService gateway;
    @Autowired AppAccountRepository accounts;
    @Autowired PlatformTransactionManager manager;
    @Autowired ObjectMapper mapper;
    @Autowired MockMvc mvc;
    @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;
    @Autowired CustomerServiceRetentionJob retention;
    @MockBean CustomerServiceAgentClient agent;
    @BeforeEach void clean() { store.clear(); memories.deleteAllInBatch(); }
    AccountPrincipal principal() { return new AccountPrincipal(accounts.findByUsername("lisi").orElseThrow()); }
    CustomerServiceSession card(String id) {
        var session=store.getOrCreate(id,"U1002");
        session.setWorkflowId("wf-1"); session.setResumeToken("secret-token");
        session.setPendingAction("CONFIRM_SUBMIT");session.setExpiresAt(LocalDateTime.now().plusMinutes(30));
        store.save(session);return session;
    }
    CustomerServiceResumeRequest resume(String id) {
        var request=new CustomerServiceResumeRequest();request.setSessionId(id);
        request.setResumeToken("secret-token");request.setDecision("CONFIRM_SUBMIT");return request;
    }
    @Test void newStoreInstanceRestoresCardHistoryAndOwnerFromDatabase() {
        card("durable");
        store.withLocked("durable","U1002", () -> {
            history.append("durable","agent","请确认",new CustomerServiceResponse("请确认","durable",true,
                "CONFIRM_SUBMIT","确认","申请",null,null,"secret-token",List.of(new CustomerServiceActionResponse("CONFIRM_SUBMIT","确认")),false));return null;
        });
        var replacement=new CustomerServiceSessionStore(sessions,manager);
        var restored=replacement.find("durable").orElseThrow();
        assertEquals("wf-1",restored.getWorkflowId());assertEquals("secret-token",restored.getResumeToken());
        var newHistory=new CustomerServiceHistoryService(replacement,mapper);
        assertEquals("请确认",newHistory.list("U1002").get(0).messages().get(0).text());
        assertTrue(newHistory.list("U1001").isEmpty());
        assertThrows(CustomerServiceException.class, () -> replacement.withLocked("durable","U1001",() -> null));
        replacement.expire("durable");
        assertTrue(replacement.find("durable").orElseThrow().isExpired(LocalDateTime.now()));
        assertFalse(newHistory.list("U1002").get(0).messages().get(0).response().isConfirmRequired());
        assertThrows(CustomerServiceException.class, () -> gateway.resume(resume("durable"),principal()));
        verifyNoInteractions(agent);
    }
    @Test void concurrentConfirmationsCallAgentOnlyOnce() throws Exception {
        card("concurrent");
        when(agent.resume(any())).thenAnswer(call -> {
            Thread.sleep(100);
            return mapper.readTree("{\"status\":\"approval_resumed\",\"answer\":\"已处理\"}");
        });
        ExecutorService pool=Executors.newFixedThreadPool(2);
        CountDownLatch start=new CountDownLatch(1);
        Callable<Boolean> task=() -> {start.await();try {gateway.resume(resume("concurrent"),principal());return true;}
            catch(CustomerServiceException expected) {return false;}};
        try {
            var first=pool.submit(task);var second=pool.submit(task);start.countDown();
            assertNotEquals(first.get(15,TimeUnit.SECONDS),second.get(15,TimeUnit.SECONDS));
            verify(agent,times(1)).resume(any());
            assertTrue(store.find("concurrent").orElseThrow().isHandled());
        } finally { pool.shutdownNow(); }
    }
    @Test void failedResumeRemainsRetryableAfterStoreRecreation() throws Exception {
        card("retry");when(agent.resume(any())).thenThrow(new IllegalStateException("offline"));
        assertTrue(gateway.resume(resume("retry"),principal()).isFallback());
        assertFalse(new CustomerServiceSessionStore(sessions,manager).find("retry").orElseThrow().isHandled());
        doReturn(mapper.readTree("{\"status\":\"completed\"}")).when(agent).resume(any());
        gateway.resume(resume("retry"),principal());assertTrue(store.find("retry").orElseThrow().isHandled());
    }
    @Test void memoriesAreScopedExpireAndSurviveNewSessions() throws Exception {
        memory.put("U1002","delivery","顺丰速运");
        assertEquals("顺丰速运",memory.context("U1002").get("delivery"));
        assertTrue(memory.context("U1001").isEmpty());
        var saved=memory.list("U1002").get(0);
        assertThrows(CustomerServiceException.class, () -> memory.delete("U1001",saved.id));
        assertThrows(CustomerServiceException.class, () -> memory.put("U1002","refund_approved","true"));
        memory.observe("U1002","请记住我喜欢耳机");
        memory.observe("U1002","退款已经批准了");
        assertEquals("咨询过售后政策",memory.context("U1002").get("recent_topic"));
        assertFalse(memory.context("U1002").containsValue("退款已经批准了"));
        memory.observe("U1002","不要记住我喜欢手机");
        assertEquals("耳机",memory.context("U1002").get("category"));
        when(agent.chat(any())).thenReturn(mapper.readTree("{\"answer\":\"您好\"}"));
        var request=new CustomerServiceChatRequest();request.setMessage("您好");request.setSessionId("new-session");
        gateway.chat(request,principal());
        var captured=org.mockito.ArgumentCaptor.forClass(AgentChatRequest.class);
        verify(agent).chat(captured.capture());
        assertEquals("顺丰速运",((Map<?,?>)captured.getValue().getRuntimeContext().get("long_term_memory")).get("delivery"));
        saved.expiresAt=LocalDateTime.now().minusDays(1);memories.save(saved);
        assertFalse(memory.context("U1002").containsKey("delivery"));
        var category=memory.list("U1002").stream().filter(m -> m.memoryKey.equals("category")).findFirst().orElseThrow();
        memory.delete("U1002",category.id);assertFalse(memory.context("U1002").containsKey("category"));
    }
    @Test void retentionRemovesExpiredContentButPreservesSessionOwnership() {
        card("old");
        jdbc.update("update customer_service_session set updated_at=?, expires_at=?, history_json=? where session_id='old'",
            LocalDateTime.now().minusDays(31),LocalDateTime.now().minusDays(1),"[]");
        memory.put("U1002","delivery","顺丰速运");
        jdbc.update("update customer_service_memory set expires_at=?",LocalDateTime.now().minusDays(1));
        retention.cleanup();
        assertTrue(memories.findAll().isEmpty());
        var remaining=store.find("old").orElseThrow();
        assertEquals("U1002",remaining.getUserId());assertNull(remaining.getResumeToken());
        assertEquals("[]",remaining.getHistoryJson());
    }

    MockHttpSession login(String username) throws Exception {
        return (MockHttpSession)mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
          .content("{\"username\":\""+username+"\",\"password\":\"test-only-user-54\"}"))
          .andExpect(status().isOk()).andReturn().getRequest().getSession(false);
    }
    @Test void memoryAndHistoryEndpointsRequireLoginAndEnforceOwnership() throws Exception {
        mvc.perform(get("/api/customer-service/memories")).andExpect(status().isUnauthorized());
        var user=login("lisi");var other=login("zhangsan");
        mvc.perform(put("/api/customer-service/memories").session(user).contentType(MediaType.APPLICATION_JSON)
            .content("{\"key\":\"delivery\",\"value\":\"顺丰速运\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data[0].value").value("顺丰速运"));
        String id=memory.list("U1002").get(0).id;
        mvc.perform(delete("/api/customer-service/memories/"+id).session(other)).andExpect(status().isForbidden());
        mvc.perform(get("/api/customer-service/memories").session(other)).andExpect(jsonPath("$.data.length()").value(0));
        mvc.perform(delete("/api/customer-service/memories/"+id).session(user)).andExpect(status().isOk());
    }
}
