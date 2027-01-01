package com.portfolio.commerce.app.service;

import com.portfolio.commerce.app.dto.CurrentAccountResponse;
import com.portfolio.commerce.app.dto.RegisterRequest;
import com.portfolio.commerce.app.entity.AppAccount;
import com.portfolio.commerce.app.entity.BalanceAccount;
import com.portfolio.commerce.app.entity.UserPreference;
import com.portfolio.commerce.app.entity.UserProfile;
import com.portfolio.commerce.app.repository.AppAccountRepository;
import com.portfolio.commerce.app.repository.BalanceAccountRepository;
import com.portfolio.commerce.app.repository.UserPreferenceRepository;
import com.portfolio.commerce.app.repository.UserProfileRepository;
import com.portfolio.commerce.app.security.AccountPrincipal;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {

    private static final Pattern REGISTRATION_USERNAME = Pattern.compile("[a-zA-Z0-9_]{3,32}");

    private final AppAccountRepository appAccountRepository;
    private final UserProfileRepository userProfileRepository;
    private final UserPreferenceRepository userPreferenceRepository;
    private final BalanceAccountRepository balanceAccountRepository;
    private final PasswordEncoder passwordEncoder;
    private final Clock clock;

    public AuthService(AppAccountRepository appAccountRepository, UserProfileRepository userProfileRepository,
                       UserPreferenceRepository userPreferenceRepository, BalanceAccountRepository balanceAccountRepository,
                       PasswordEncoder passwordEncoder, Clock clock) {
        this.appAccountRepository = appAccountRepository;
        this.userProfileRepository = userProfileRepository;
        this.userPreferenceRepository = userPreferenceRepository;
        this.balanceAccountRepository = balanceAccountRepository;
        this.passwordEncoder = passwordEncoder;
        this.clock = clock;
    }

    @Transactional
    public void register(RegisterRequest request) {
        String username = request.getUsername() == null ? "" : request.getUsername().strip();
        if (!REGISTRATION_USERNAME.matcher(username).matches()) {
            throw BusinessException.badRequest("INVALID_USERNAME", "账号须为 3–32 位英文字母、数字或下划线");
        }
        String nickname = request.getNickname() == null ? "" : request.getNickname().strip();
        if (nickname.isEmpty() || nickname.length() > 40) {
            throw BusinessException.badRequest("INVALID_NICKNAME", "昵称须为 1–40 个字符");
        }
        String password = request.getPassword();
        if (password == null || password.isBlank() || password.codePointCount(0, password.length()) < 8
            || password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw BusinessException.badRequest("INVALID_PASSWORD", "密码至少 8 个字符，且 UTF-8 编码后最多 72 字节");
        }

        String userId = "U-" + UUID.randomUUID();
        LocalDateTime now = LocalDateTime.now(clock);
        AppAccount account = new AppAccount(username.toLowerCase(Locale.ROOT), passwordEncoder.encode(password),
            "USER", true, userId, now, now);
        try {
            appAccountRepository.saveAndFlush(account);
        } catch (DataIntegrityViolationException ex) {
            throw BusinessException.conflict("USERNAME_TAKEN", "该账号已被使用");
        }
        userProfileRepository.save(new UserProfile(userId, nickname, "normal", "low"));
        userPreferenceRepository.save(new UserPreference(userId, "", "", null, null, false));
        balanceAccountRepository.save(new BalanceAccount(userId, BigDecimal.ZERO, now, now));
    }

    public CurrentAccountResponse toResponse(AccountPrincipal principal) {
        if ("ADMIN".equals(principal.getRole())) {
            return new CurrentAccountResponse(principal.getAccountId(), principal.getUsername(), principal.getRole(),
                null, "管理员", null, null, "/admin");
        }
        UserProfile profile = userProfileRepository.findByUserId(principal.getUserId())
            .orElseThrow(() -> new IllegalArgumentException("User not found: " + principal.getUserId()));
        return new CurrentAccountResponse(principal.getAccountId(), principal.getUsername(), principal.getRole(),
            profile.getUserId(), profile.getNickname(), profile.getMobile(), profile.getMemberLevel(), "/").withAvatarUrl(profile.getAvatarUrl()).withVerifiedMobile(
                appAccountRepository.findById(principal.getAccountId()).map(AppAccount::getVerifiedMobile).orElse(null));
    }
}
