package com.portfolio.commerce.app.service;
import com.portfolio.commerce.app.entity.CustomerServiceMemory;
import com.portfolio.commerce.app.repository.*;
import java.time.*;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.HttpStatus;

@Service
public class CustomerServiceMemoryService {
    private final CustomerServiceMemoryRepository memories;
    private final UserProfileRepository users;
    private final Clock clock;
    private static final Map<String,List<String>> ALLOWED = Map.of(
        "delivery", List.of("顺丰速运", "普通快递"),
        "category", List.of("手机", "耳机", "充电器", "音箱", "平板", "笔记本"));
    public CustomerServiceMemoryService(CustomerServiceMemoryRepository memories, UserProfileRepository users, Clock clock) {
        this.memories=memories; this.users=users; this.clock=clock;
    }
    public List<CustomerServiceMemory> list(String owner) {
        return memories.findByUserIdAndExpiresAtAfterOrderByUpdatedAtDesc(owner, LocalDateTime.now(clock));
    }
    public Map<String,String> context(String owner) {
        Map<String,String> result = new HashMap<>();
        for (var memory : list(owner)) result.put(memory.memoryKey, memory.value);
        return result;
    }
    private void lock(String owner) {
        users.findLockedByUserId(owner).orElseThrow(() -> new CustomerServiceException(HttpStatus.NOT_FOUND,"NOT_FOUND","用户不存在"));
    }
    @Transactional
    public void put(String owner, String key, String value) {
        if (key == null || value == null || !ALLOWED.containsKey(key) || !ALLOWED.get(key).contains(value)) throw new CustomerServiceException(
            HttpStatus.BAD_REQUEST,"INVALID_MEMORY","请选择支持的配送或品类偏好");
        lock(owner);
        memories.save(new CustomerServiceMemory(owner,key,value,"explicit_user_preference",LocalDateTime.now(clock)));
    }
    @Transactional
    public void delete(String owner, String id) {
        lock(owner);
        var memory=memories.findById(id).orElseThrow(() -> new CustomerServiceException(HttpStatus.NOT_FOUND,"NOT_FOUND","记忆不存在"));
        if (!memory.userId.equals(owner)) throw new CustomerServiceException(HttpStatus.FORBIDDEN,"FORBIDDEN","无权删除此记忆");
        memories.delete(memory);
    }
    @Transactional
    public void observe(String owner, String message) {
        lock(owner);
        // Keep only coarse topic labels; never retain raw messages or assert transaction outcomes.
        String topic = null;
        if (message.contains("退款") || message.contains("退货")) topic="咨询过售后政策";
        else if (message.contains("物流") || message.contains("快递到哪")) topic="咨询过物流进度";
        else if (message.contains("推荐") || message.contains("商品")) topic="咨询过商品选购";
        if (topic != null) memories.save(new CustomerServiceMemory(owner,"recent_topic",topic,"conversation_topic",LocalDateTime.now(clock)));
        // Explicit complete commands only. Negated or embedded instructions do not become preferences.
        for (var entry : ALLOWED.entrySet()) for (String value : entry.getValue()) {
            if (message.strip().matches("(?:请)?记住[，, ]*我(?:喜欢|偏好|优先使用)" + value + "[。！!]?")) {
                memories.save(new CustomerServiceMemory(owner,entry.getKey(),value,"explicit_user_preference",LocalDateTime.now(clock)));
            }
        }
    }
}
