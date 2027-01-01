package com.portfolio.commerce.app.service;

import com.portfolio.commerce.app.entity.BalanceTransaction;
import com.portfolio.commerce.app.repository.*;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MembershipService {
    private final UserProfileRepository profiles;
    private final BalanceAccountRepository balances;
    private final BalanceTransactionRepository transactions;
    private final Clock clock;

    public MembershipService(UserProfileRepository profiles, BalanceAccountRepository balances,
                             BalanceTransactionRepository transactions, Clock clock) {
        this.profiles = profiles; this.balances = balances; this.transactions = transactions; this.clock = clock;
    }

    public record Plan(String level, String label, BigDecimal price, BigDecimal upgradePrice,
                       boolean upgradeAvailable, String benefit) {}
    public record Status(String currentLevel, String currentLabel, BigDecimal balance, String validity, List<Plan> plans) {}
    public record UpgradeRequest(String targetLevel, String expectedLevel) {}

    private BigDecimal price(String level) {
        if ("normal".equals(level)) return new BigDecimal("0.00");
        if ("silver".equals(level)) return new BigDecimal("29.00");
        if ("gold".equals(level)) return new BigDecimal("99.00");
        throw BusinessException.badRequest("MEMBER_LEVEL_INVALID", "会员等级无效，请刷新页面后重试");
    }

    private String label(String level) {
        return switch (level) { case "normal" -> "普通会员"; case "silver" -> "银卡会员"; case "gold" -> "金卡会员"; default -> "未知会员"; };
    }

    @Transactional(readOnly = true)
    public Status status(String userId) {
        var profile = profiles.findByUserId(userId).orElseThrow(() -> BusinessException.notFound("USER_NOT_FOUND", "用户不存在"));
        var balance = balances.findByUserId(userId).orElseThrow(() -> BusinessException.notFound("BALANCE_ACCOUNT_NOT_FOUND", "余额账户不存在"));
        var currentPrice = price(profile.getMemberLevel());
        var plans = List.of("normal", "silver", "gold").stream().map(level -> {
            var difference = price(level).subtract(currentPrice);
            String benefit = switch (level) {
                case "silver" -> "可参加银卡及以上会员活动，具体优惠以商品页和结算页为准";
                case "gold" -> "可参加银卡及金卡专享活动，具体优惠以商品页和结算页为准";
                default -> "享受普通用户购物服务及无会员限制的活动";
            };
            return new Plan(level, label(level), price(level), difference.max(BigDecimal.ZERO), difference.signum() > 0, benefit);
        }).toList();
        return new Status(profile.getMemberLevel(), label(profile.getMemberLevel()), balance.getAvailableBalance(), "长期有效，无需续费", plans);
    }

    @Transactional
    public Status upgrade(String userId, UpgradeRequest request) {
        if (request == null || request.targetLevel() == null || request.expectedLevel() == null)
            throw BusinessException.badRequest("MEMBER_REQUEST_INVALID", "请选择目标会员等级");
        BigDecimal targetPrice = price(request.targetLevel());
        // 同一用户升级串行执行，第二次提交会看到已更新的等级。
        var profile = profiles.findLockedByUserId(userId).orElseThrow(() -> BusinessException.notFound("USER_NOT_FOUND", "用户不存在"));
        String previous = profile.getMemberLevel();
        if (!previous.equals(request.expectedLevel()))
            throw BusinessException.conflict("MEMBER_LEVEL_CHANGED", "会员等级已变更，请刷新后查看，本次未扣款");
        BigDecimal amount = targetPrice.subtract(price(previous));
        if (amount.signum() <= 0)
            throw BusinessException.badRequest("MEMBER_UPGRADE_INVALID", "只能升级到更高等级，不能重复购买或降级");
        var account = balances.findLockedByUserId(userId).orElseThrow(() -> BusinessException.notFound("BALANCE_ACCOUNT_NOT_FOUND", "余额账户不存在"));
        BigDecimal before = account.getAvailableBalance();
        if (before.compareTo(amount) < 0)
            throw BusinessException.badRequest("BALANCE_NOT_ENOUGH", "账户余额不足，无法升级会员");
        var now = LocalDateTime.now(clock);
        var after = before.subtract(amount);
        account.updateBalance(after, now);
        profile.updateMemberLevel(request.targetLevel());
        transactions.save(new BalanceTransaction("MEM-" + UUID.randomUUID(), userId, null, null,
            "MEMBERSHIP_UPGRADE", amount.negate(), before, after,
            label(previous) + "升级" + label(request.targetLevel()) + "（长期有效）", now));
        return status(userId);
    }
}
