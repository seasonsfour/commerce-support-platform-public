package com.portfolio.commerce.app.service;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.portfolio.commerce.app.dto.CustomerServiceResponse;
import com.portfolio.commerce.app.session.*;
import java.time.LocalDateTime;
import java.util.*;
import org.springframework.stereotype.Service;

@Service
public class CustomerServiceHistoryService {
    public record Message(String from, String text, CustomerServiceResponse response) {}
    public record Conversation(String sessionId, LocalDateTime updatedAt, List<Message> messages) {}
    private final CustomerServiceSessionStore store;
    private final ObjectMapper mapper;
    public CustomerServiceHistoryService(CustomerServiceSessionStore store, ObjectMapper mapper) {this.store=store;this.mapper=mapper;}
    private List<Message> read(CustomerServiceSession session) {
        try { return mapper.readValue(session.getHistoryJson(), new TypeReference<ArrayList<Message>>() {}); }
        catch (Exception ex) { throw new IllegalStateException("Cannot read customer service history", ex); }
    }
    public void append(String id, String role, String text, CustomerServiceResponse response) {
        var session=store.find(id).orElseThrow();
        var history=read(session);
        history.add(new Message(role,text,response));
        if (history.size()>100) history=new ArrayList<>(history.subList(history.size()-100,history.size()));
        try { session.setHistoryJson(mapper.writeValueAsString(history)); }
        catch (Exception ex) {throw new IllegalStateException("Cannot save customer service history",ex);}
        store.save(session);
    }
    public List<Conversation> list(String owner) {
        return store.list(owner).stream().filter(s -> !"[]".equals(s.getHistoryJson())).map(s -> new Conversation(s.getSessionId(),s.getUpdatedAt(), read(s).stream().map(m -> {
            var response=m.response();
            if (response!=null && response.isConfirmRequired() && (s.isHandled() || s.isExpired(LocalDateTime.now())
                || !Objects.equals(s.getResumeToken(),response.getResumeToken()))) {
                response=new CustomerServiceResponse(response.getAnswer(),response.getSessionId(),false,null,null,null,
                    response.getRelatedOrderNo(),response.getRelatedAfterSaleNo(),null,List.of(),false);
            }
            return new Message(m.from(),m.text(),response);
        }).toList())).toList();
    }
}
