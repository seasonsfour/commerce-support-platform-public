package com.portfolio.commerce.app.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;

@Entity
@org.hibernate.annotations.DynamicUpdate
public class UserProfile {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private String userId;

    private String nickname;

    private String mobile;

    private String memberLevel;

    private String riskLevel;

    @Column(columnDefinition = "LONGBLOB")
    private byte[] avatar;
    private String avatarVersion;

    public byte[] getAvatar() { return avatar; }
    public String getAvatarUrl() {
        return avatarVersion == null ? null : "/api/shop/profile/avatar?v=" + avatarVersion;
    }
    public void updateAvatar(byte[] avatar) {
        this.avatar = avatar;
        this.avatarVersion = java.util.UUID.randomUUID().toString();
    }

    protected UserProfile() {
    }

    public UserProfile(String userId, String nickname, String memberLevel, String riskLevel) {
        this(userId, nickname, null, memberLevel, riskLevel);
    }

    public UserProfile(String userId, String nickname, String mobile, String memberLevel, String riskLevel) {
        this.userId = userId;
        this.nickname = nickname;
        this.mobile = mobile;
        this.memberLevel = memberLevel;
        this.riskLevel = riskLevel;
    }

    public Long getId() {
        return id;
    }

    public String getUserId() {
        return userId;
    }

    public String getNickname() {
        return nickname;
    }

    public String getMobile() {
        return mobile;
    }

    public String getMemberLevel() {
        return memberLevel;
    }

    public void updateMemberLevel(String memberLevel) {
        this.memberLevel = memberLevel;
    }

    public String getRiskLevel() {
        return riskLevel;
    }

    public void updateDisplayProfile(String nickname, String mobile) {
        this.nickname = nickname;
        this.mobile = mobile;
    }
}
