package com.portfolio.commerce.app.repository;

import com.portfolio.commerce.app.entity.ApprovalRecord;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ApprovalRecordRepository extends JpaRepository<ApprovalRecord, Long> {

    List<ApprovalRecord> findByTargetNoOrderByCreatedAtDesc(String targetNo);
}
