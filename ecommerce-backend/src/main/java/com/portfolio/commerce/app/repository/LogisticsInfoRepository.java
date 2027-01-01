package com.portfolio.commerce.app.repository;

import com.portfolio.commerce.app.entity.LogisticsInfo;
import com.portfolio.commerce.app.entity.OrderEntity;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface LogisticsInfoRepository extends JpaRepository<LogisticsInfo, Long> {

    Optional<LogisticsInfo> findByOrderEntity(OrderEntity orderEntity);
}
