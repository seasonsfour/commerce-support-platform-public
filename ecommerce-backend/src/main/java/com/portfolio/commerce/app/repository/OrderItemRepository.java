package com.portfolio.commerce.app.repository;

import com.portfolio.commerce.app.entity.OrderEntity;
import com.portfolio.commerce.app.entity.OrderItem;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OrderItemRepository extends JpaRepository<OrderItem, Long> {

    List<OrderItem> findByOrderEntityInOrderByIdAsc(List<OrderEntity> orders);

    List<OrderItem> findByOrderEntity(OrderEntity orderEntity);
}
