package com.portfolio.commerce.app.entity;
import jakarta.persistence.*;
import java.time.LocalDateTime;
@Entity
@Table(indexes = @Index(name="idx_memory_owner_expiry", columnList="userId,expiresAt"))
public class CustomerServiceMemory {
    @Id public String id;
    @Column(nullable=false, updatable=false) public String userId;
    public String memoryKey;
    @Column(name="memory_value") public String value;
    public String source;
    public LocalDateTime updatedAt;
    public LocalDateTime expiresAt;
    protected CustomerServiceMemory() {}
    public CustomerServiceMemory(String owner, String key, String value, String source, LocalDateTime now) {
        this.id = java.util.UUID.nameUUIDFromBytes((owner + ":" + key).getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
        this.userId=owner; this.memoryKey=key; this.value=value; this.source=source;
        this.updatedAt=now; this.expiresAt=now.plusDays(key.equals("recent_topic") ? 30 : 180);
    }
}
