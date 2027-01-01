package com.portfolio.commerce.app.repository;

import com.portfolio.commerce.app.entity.SmsState;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.*;

public interface SmsStateRepository extends JpaRepository<SmsState, String> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from SmsState s where s.id = 'guard'")
    Optional<SmsState> lockGuard();
    @Modifying
    @Query("delete from SmsState s where s.expiresAt < :now and s.id <> 'guard'")
    void deleteExpired(long now);
}
