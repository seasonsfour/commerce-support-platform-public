package com.portfolio.commerce.app;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.portfolio.commerce.app.entity.*;
import com.portfolio.commerce.app.repository.*;
import com.portfolio.commerce.app.service.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.http.MediaType;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class MembershipTests {
    @Autowired MembershipService membership;
    @Autowired UserProfileRepository profiles;
    @Autowired BalanceAccountRepository balances;
    @Autowired BalanceTransactionRepository transactions;
    @Autowired MockMvc mvc;

    String user(String level, String amount) {
        String id = "M-" + UUID.randomUUID();
        profiles.save(new UserProfile(id, "会员测试", level, "low"));
        balances.save(new BalanceAccount(id, new BigDecimal(amount), LocalDateTime.now(), LocalDateTime.now()));
        return id;
    }
    MembershipService.UpgradeRequest request(String target, String current) {
        return new MembershipService.UpgradeRequest(target, current);
    }
    void balance(String id, String expected) {
        assertEquals(0, balances.findByUserId(id).orElseThrow().getAvailableBalance().compareTo(new BigDecimal(expected)));
    }
    @Test void normalToSilverThenGoldChargesOnlyDifference() {
        String id = user("normal", "100.00");
        var silver = membership.upgrade(id, request("silver", "normal"));
        assertEquals("silver", silver.currentLevel()); balance(id, "71.00");
        assertEquals(0, silver.plans().get(2).upgradePrice().compareTo(new BigDecimal("70.00")));
        assertEquals("gold", membership.upgrade(id, request("gold", "silver")).currentLevel());
        balance(id, "1.00");
        var rows = transactions.findByUserIdOrderByCreatedAtDesc(id);
        assertEquals(2, rows.size());
        assertTrue(rows.stream().allMatch(r -> r.getType().equals("MEMBERSHIP_UPGRADE")));
    }
    @Test void directGoldAndSeededSilverHaveSamePricing() {
        String id = user("normal", "99");
        membership.upgrade(id, request("gold", "normal")); balance(id, "0");
        String silver = user("silver", "70");
        membership.upgrade(silver, request("gold", "silver")); balance(silver, "0");
    }
    @Test void insufficientBalanceDoesNotChangeMembershipOrLedger() {
        String id = user("normal", "28.99");
        assertThrows(BusinessException.class, () -> membership.upgrade(id, request("silver", "normal")));
        assertEquals("normal", profiles.findByUserId(id).orElseThrow().getMemberLevel());
        balance(id, "28.99"); assertTrue(transactions.findByUserIdOrderByCreatedAtDesc(id).isEmpty());
    }
    @Test void staleDuplicateDowngradeAndUnknownLevelNeverCharge() {
        String id = user("silver", "100");
        for (var req : new MembershipService.UpgradeRequest[]{request("silver","silver"), request("normal","silver"), request("gold","normal"), request("diamond","silver")})
            assertThrows(BusinessException.class, () -> membership.upgrade(id, req));
        balance(id, "100"); assertTrue(transactions.findByUserIdOrderByCreatedAtDesc(id).isEmpty());
    }
    @Test void concurrentSubmissionsChargeOnce() throws Exception {
        String id = user("normal", "100");
        var pool = Executors.newFixedThreadPool(2);
        var start = new CountDownLatch(1);
        Callable<Boolean> task = () -> { start.await(); try { membership.upgrade(id, request("silver", "normal")); return true; } catch (BusinessException expected) { return false; } };
        try {
            var a = pool.submit(task); var b = pool.submit(task); start.countDown();
            assertNotEquals(a.get(15, TimeUnit.SECONDS), b.get(15, TimeUnit.SECONDS));
            balance(id, "71"); assertEquals(1, transactions.findByUserIdOrderByCreatedAtDesc(id).size());
        } finally { pool.shutdownNow(); }
    }
    @Test void anonymousCannotUpgrade() throws Exception {
        mvc.perform(post("/api/shop/membership/upgrade").contentType(MediaType.APPLICATION_JSON)
            .content("{\"targetLevel\":\"gold\",\"expectedLevel\":\"normal\"}"))
            .andExpect(status().isUnauthorized());
    }
}
