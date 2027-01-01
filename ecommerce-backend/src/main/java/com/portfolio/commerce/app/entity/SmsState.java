package com.portfolio.commerce.app.entity;

import jakarta.persistence.*;

/** Short-lived rate counters and challenges, never stores verification codes. */
@Entity
public class SmsState {
    @Id @Column(length = 160)
    public String id;
    public String phone;
    public String purpose;
    public String owner;
    public String previousPhone;
    public long expiresAt;
    public int attempts;
    public boolean used;
    public SmsState() {}
    public SmsState(String id, long expiresAt) { this.id = id; this.expiresAt = expiresAt; }
}
