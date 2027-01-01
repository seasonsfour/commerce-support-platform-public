package com.portfolio.commerce.app.repository;

import com.portfolio.commerce.app.entity.OrderEntity;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

public interface OrderRepository extends JpaRepository<OrderEntity, Long> {

    Page<OrderEntity> findByUserId(String userId, Pageable pageable);

    Page<OrderEntity> findByUserIdAndStatus(String userId, String status, Pageable pageable);

    Optional<OrderEntity> findByOrderNo(String orderNo);

    Optional<OrderEntity> findByOrderNoAndUserId(String orderNo, String userId);

    List<OrderEntity> findByUserIdOrderByCreatedAtDesc(String userId);

    List<OrderEntity> findByUserIdAndStatusOrderByCreatedAtDesc(String userId, String status);
}
