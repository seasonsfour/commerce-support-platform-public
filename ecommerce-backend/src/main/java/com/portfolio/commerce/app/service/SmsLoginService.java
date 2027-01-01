package com.portfolio.commerce.app.service;

import com.portfolio.commerce.app.entity.*;
import com.portfolio.commerce.app.repository.*;
import com.portfolio.commerce.app.security.AccountPrincipal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.math.BigDecimal;
import java.util.Objects;
import java.util.UUID;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SmsLoginService {
    private final SmsStateRepository states;
    private final AppAccountRepository accounts;
    private final UserProfileRepository profiles;
    private final UserPreferenceRepository preferences;
    private final BalanceAccountRepository balances;
    private final AliyunSmsGateway gateway;
    private final PasswordEncoder passwords;
    private final Clock clock;
    public SmsLoginService(SmsStateRepository states, AppAccountRepository accounts, UserProfileRepository profiles,
            UserPreferenceRepository preferences, BalanceAccountRepository balances, AliyunSmsGateway gateway,
            PasswordEncoder passwords, Clock clock) {
        this.states = states; this.accounts = accounts; this.profiles = profiles; this.preferences = preferences;
        this.balances = balances; this.gateway = gateway; this.passwords = passwords; this.clock = clock;
    }
    @EventListener(ApplicationReadyEvent.class)
    public void initialize() {
        if (!states.existsById("guard")) {
            try { states.saveAndFlush(new SmsState("guard", Long.MAX_VALUE)); }
            catch (org.springframework.dao.DataIntegrityViolationException ex) {
                if (!states.existsById("guard")) throw ex;
            }
        }
    }
    public record Sent(String challengeId, int retryAfter, int expiresIn) {}
    public record Proof(String challengeId, String code) {}
    private void lock() { states.lockGuard().orElseThrow(() -> new BusinessException(HttpStatus.SERVICE_UNAVAILABLE, "SMS_STARTING", "短信服务正在启动")); }
    private String phone(String value) {
        if (value == null || !value.matches("1[3-9][0-9]{9}")) throw BusinessException.badRequest("INVALID_MOBILE", "请输入正确的 11 位手机号");
        return value;
    }
    private AppAccount account(String userId) {
        AppAccount a = accounts.findByUserId(userId).orElseThrow(() -> BusinessException.forbidden("ACCOUNT_DISABLED", "账号不可用"));
        ensureEnabled(a); return a;
    }
    private void ensureEnabled(AppAccount a) {
        if (!Boolean.TRUE.equals(a.getEnabled()) || !"USER".equals(a.getRole())) throw BusinessException.forbidden("ACCOUNT_DISABLED", "账号不可用");
    }
    private void limit(String key, int max, long seconds) {
        long now = clock.millis();
        SmsState state = states.findById(key).orElse(new SmsState(key, now + seconds * 1000));
        if (state.expiresAt <= now) { state.expiresAt = now + seconds * 1000; state.attempts = 0; }
        if (state.attempts >= max) throw new BusinessException(HttpStatus.TOO_MANY_REQUESTS, "SMS_RATE_LIMIT", "操作过于频繁，请稍后再试");
        state.attempts++; states.save(state);
    }
    // DB guard serializes SMS operations across instances; errors must retain rate/attempt counters.
    @Transactional(noRollbackFor = BusinessException.class)
    public Sent send(String mobile, String purpose, String owner, String userId, String ip) {
        if (!gateway.available()) throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE, "SMS_NOT_CONFIGURED", "短信登录暂未开通，请使用账号密码登录");
        lock();
        String previous = null;
        if (!"login".equals(purpose)) {
            if (userId == null || !("bind".equals(purpose) || "old".equals(purpose))) throw BusinessException.forbidden("INVALID_PURPOSE", "无权执行此操作");
            previous = account(userId).getVerifiedMobile();
            if ("old".equals(purpose)) mobile = previous;
        }
        mobile = phone(mobile);
        long now = clock.millis();
        states.deleteExpired(now);
        limit("minute:" + mobile, 1, 60);
        limit("day:" + mobile, 10, 86400);
        limit("ip:" + ip, 20, 3600);
        limit("global", 100, 86400);
        // Invalidate earlier challenges for this phone and purpose, including those from other browsers.
        String latestKey = "latest:" + purpose + ":" + mobile;
        SmsState latest = states.findById(latestKey).orElse(new SmsState(latestKey, now + 300000));
        if (latest.owner != null) states.findById(latest.owner).ifPresent(s -> s.used = true);
        String id = UUID.randomUUID().toString();
        SmsState challenge = new SmsState(id, now + 300000);
        challenge.phone = mobile; challenge.purpose = purpose; challenge.owner = owner;
        challenge.previousPhone = previous;
        gateway.send(mobile, purpose, id);
        latest.owner = id; latest.expiresAt = now + 300000;
        states.save(latest); states.save(challenge);
        return new Sent(id, 60, 300);
    }
    private SmsState check(Proof proof, String purpose, String owner) {
        if (proof == null || proof.challengeId() == null || proof.code() == null || !proof.code().matches("[0-9]{6}")) throw invalid();
        SmsState s = states.findById(proof.challengeId()).orElseThrow(this::invalid);
        if (!Objects.equals(s.owner, owner) || !purpose.equals(s.purpose) || s.used || s.expiresAt <= clock.millis() || s.attempts >= 5) throw invalid();
        s.attempts++;
        if (!gateway.verify(s.phone, purpose, s.id, proof.code())) throw invalid();
        s.used = true;
        return s;
    }
    private BusinessException invalid() { return BusinessException.badRequest("INVALID_SMS_CODE", "验证码错误、已使用或已过期，请重试或重新获取"); }
    @Transactional(noRollbackFor = BusinessException.class)
    public AccountPrincipal login(Proof proof, String owner) {
        lock();
        SmsState verified = check(proof, "login", owner);
        AppAccount a = accounts.findByVerifiedMobile(verified.phone).orElse(null);
        if (a == null) {
            String id = UUID.randomUUID().toString(), userId = "U-" + id;
            LocalDateTime now = LocalDateTime.now(clock);
            a = new AppAccount("sms_" + id.replace("-", ""), passwords.encode(UUID.randomUUID().toString()), "USER", true, userId, now, now);
            a.bindMobile(verified.phone); accounts.saveAndFlush(a);
            profiles.save(new UserProfile(userId, "用户" + verified.phone.substring(7), verified.phone, "normal", "low"));
            preferences.save(new UserPreference(userId, "", "", null, null, false));
            balances.save(new BalanceAccount(userId, BigDecimal.ZERO, now, now));
        }
        ensureEnabled(a);
        return new AccountPrincipal(a);
    }
    @Transactional(noRollbackFor = BusinessException.class)
    public void bind(Proof proof, Proof oldProof, String owner, String userId) {
        lock();
        AppAccount a = account(userId);
        SmsState target = check(proof, "bind", owner);
        if (!Objects.equals(target.previousPhone, a.getVerifiedMobile())) throw invalid();
        if (a.getVerifiedMobile() != null) {
            SmsState old = check(oldProof, "old", owner);
            if (!a.getVerifiedMobile().equals(old.phone)) throw invalid();
        }
        var occupied = accounts.findByVerifiedMobile(target.phone);
        if (occupied.isPresent() && !occupied.get().getId().equals(a.getId())) throw BusinessException.conflict("MOBILE_IN_USE", "该手机号已绑定其他账号");
        a.bindMobile(target.phone);
    }
}
