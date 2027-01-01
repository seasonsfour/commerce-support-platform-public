package com.portfolio.commerce.app.repository;
import com.portfolio.commerce.app.entity.CustomerServiceMemory;
import org.springframework.data.jpa.repository.JpaRepository;
import java.time.LocalDateTime;
import java.util.List;
public interface CustomerServiceMemoryRepository extends JpaRepository<CustomerServiceMemory,String> {
    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.data.jpa.repository.Query("delete from CustomerServiceMemory m where m.expiresAt <= :now")
    int deleteExpired(@org.springframework.data.repository.query.Param("now") LocalDateTime now);
    List<CustomerServiceMemory> findByUserIdAndExpiresAtAfterOrderByUpdatedAtDesc(String owner, LocalDateTime now);
}
