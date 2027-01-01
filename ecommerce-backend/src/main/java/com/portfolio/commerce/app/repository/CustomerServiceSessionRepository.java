package com.portfolio.commerce.app.repository;
import com.portfolio.commerce.app.session.CustomerServiceSession;
import java.util.*;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;
public interface CustomerServiceSessionRepository extends JpaRepository<CustomerServiceSession, String> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from CustomerServiceSession s where s.sessionId = :id")
    Optional<CustomerServiceSession> findLocked(@Param("id") String id);
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update CustomerServiceSession s set s.historyJson = '[]', s.resumeToken = null, s.workflowId = null, s.pendingAction = null, s.handled = true, s.version = s.version + 1 where (s.historyJson <> '[]' or s.resumeToken is not null or s.workflowId is not null) and s.updatedAt < :cutoff and (s.expiresAt is null or s.expiresAt <= :now)")
    int purgeOldContent(@Param("cutoff") java.time.LocalDateTime cutoff, @Param("now") java.time.LocalDateTime now);

    List<CustomerServiceSession> findTop20ByUserIdOrderByUpdatedAtDesc(String userId);
}
