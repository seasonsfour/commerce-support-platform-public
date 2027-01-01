package com.portfolio.commerce.app.session;

import com.portfolio.commerce.app.repository.CustomerServiceSessionRepository;
import com.portfolio.commerce.app.service.CustomerServiceException;
import java.time.LocalDateTime;
import java.util.*;
import java.util.function.Supplier;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.*;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.dao.DataIntegrityViolationException;

@Component
public class CustomerServiceSessionStore {
    private final CustomerServiceSessionRepository sessions;
    private final TransactionTemplate transaction;
    private final TransactionTemplate creation;

    public CustomerServiceSessionStore(CustomerServiceSessionRepository sessions, PlatformTransactionManager manager) {
        this.sessions = sessions;
        transaction = new TransactionTemplate(manager);
        creation = new TransactionTemplate(manager);
        creation.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public CustomerServiceSession getOrCreate(String sessionId, String userId) {
        if (sessionId == null || sessionId.isBlank() || sessionId.length() > 200) {
            throw new CustomerServiceException(HttpStatus.BAD_REQUEST, "INVALID_SESSION", "会话标识不合法");
        }
        var existing = sessions.findById(sessionId);
        if (existing.isPresent()) return existing.get();
        try {
            return creation.execute(status -> sessions.saveAndFlush(new CustomerServiceSession(sessionId, userId)));
        } catch (DataIntegrityViolationException duplicate) {
            return sessions.findById(sessionId).orElseThrow(() -> duplicate);
        }
    }

    // Serializes chat/confirm/cancel across JVM instances, including the bounded Agent call.
    public <T> T withLocked(String id, String owner, Supplier<T> operation) {
        return transaction.execute(status -> {
            var session = sessions.findLocked(id).orElseThrow(() ->
                new CustomerServiceException(HttpStatus.NOT_FOUND, "NOT_FOUND", "客服会话不存在"));
            if (!session.getUserId().equals(owner)) throw new CustomerServiceException(
                HttpStatus.FORBIDDEN, "FORBIDDEN", "客服会话不属于当前用户");
            return operation.get();
        });
    }

    public Optional<CustomerServiceSession> find(String sessionId) { return sessions.findById(sessionId); }
    public List<CustomerServiceSession> list(String owner) { return sessions.findTop20ByUserIdOrderByUpdatedAtDesc(owner); }
    public void save(CustomerServiceSession session) { session.touch(); sessions.saveAndFlush(session); }
    public void clear() { sessions.deleteAllInBatch(); }
    public void expire(String id) { transaction.executeWithoutResult(status -> sessions.findLocked(id).ifPresent(s -> {
        s.setExpiresAt(LocalDateTime.now().minusSeconds(1)); sessions.save(s);
    })); }
}
