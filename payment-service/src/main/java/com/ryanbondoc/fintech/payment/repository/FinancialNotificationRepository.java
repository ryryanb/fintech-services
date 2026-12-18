package com.ryanbondoc.fintech.payment.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import com.ryanbondoc.fintech.payment.domain.FinancialNotification;

public interface FinancialNotificationRepository extends JpaRepository<FinancialNotification, UUID> {
    List<FinancialNotification> findByCustomerIdOrderByCreatedAtDesc(String customerId, Pageable pageable);
    Optional<FinancialNotification> findByIdAndCustomerId(UUID id, String customerId);
    long countByCustomerIdAndReadAtIsNull(String customerId);
    List<FinancialNotification> findByCustomerIdAndReadAtIsNull(String customerId);
    boolean existsByPaymentIdAndEventType(UUID paymentId, String eventType);
}
