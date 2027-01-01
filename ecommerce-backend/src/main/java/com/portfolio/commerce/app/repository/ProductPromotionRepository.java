package com.portfolio.commerce.app.repository;

import com.portfolio.commerce.app.entity.ProductPromotion;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ProductPromotionRepository extends JpaRepository<ProductPromotion, Long> {

    List<ProductPromotion> findByProductIdInAndActiveTrue(Collection<Long> productIds);

    List<ProductPromotion> findByProductIdAndActiveTrue(Long productId);

    List<ProductPromotion> findByPromotionName(String promotionName);
    boolean existsByPromotionName(String promotionName);

    @Modifying
    @Query("update ProductPromotion p set p.active = :active where p.promotionName = :promotionName")
    int updateActiveByPromotionName(@Param("promotionName") String promotionName, @Param("active") boolean active);


    Optional<ProductPromotion> findByProductIdAndPromotionName(Long productId, String promotionName);

    boolean existsByProductIdAndPromotionName(Long productId, String promotionName);
}
