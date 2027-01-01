package com.portfolio.commerce.app.repository;

import com.portfolio.commerce.app.entity.UserProfile;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface UserProfileRepository extends JpaRepository<UserProfile, Long> {

    Optional<UserProfile> findByUserId(String userId);

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select p from UserProfile p where p.userId = :userId")
    Optional<UserProfile> findLockedByUserId(@org.springframework.data.repository.query.Param("userId") String userId);
}
