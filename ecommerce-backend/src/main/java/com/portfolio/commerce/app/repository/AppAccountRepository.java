package com.portfolio.commerce.app.repository;

import com.portfolio.commerce.app.entity.AppAccount;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AppAccountRepository extends JpaRepository<AppAccount, Long> {

    Optional<AppAccount> findByUsername(String username);
    Optional<AppAccount> findByVerifiedMobile(String mobile);
    Optional<AppAccount> findByUserId(String userId);
}
