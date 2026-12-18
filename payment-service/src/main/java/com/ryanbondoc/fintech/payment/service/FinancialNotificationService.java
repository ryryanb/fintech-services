package com.ryanbondoc.fintech.payment.service;

import java.util.List;
import java.util.UUID;

import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.ryanbondoc.fintech.payment.domain.FinancialNotification;
import com.ryanbondoc.fintech.payment.domain.Payment;
import com.ryanbondoc.fintech.payment.repository.FinancialNotificationRepository;

@Service
public class FinancialNotificationService {
    private final FinancialNotificationRepository repository;

    public FinancialNotificationService(FinancialNotificationRepository repository) {
        this.repository = repository;
    }

    /** Called in the same DB transaction as the authoritative payment status transition. */
    @Transactional
    public void recordTerminalPayment(Payment payment) {
        String eventType = "PAYMENT_" + payment.getStatus().name();
        if (!repository.existsByPaymentIdAndEventType(payment.getId(), eventType)) {
            repository.save(new FinancialNotification(payment));
        }
    }

    @Transactional(readOnly = true)
    public List<FinancialNotification> list(String customerId, int limit) {
        if (limit < 1 || limit > 100) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "limit must be 1-100");
        return repository.findByCustomerIdOrderByCreatedAtDesc(customerId, PageRequest.of(0, limit));
    }

    @Transactional(readOnly = true)
    public long unreadCount(String customerId) {
        return repository.countByCustomerIdAndReadAtIsNull(customerId);
    }

    @Transactional
    public FinancialNotification markRead(String customerId, UUID notificationId) {
        FinancialNotification notification = repository.findByIdAndCustomerId(notificationId, customerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Notification not found."));
        notification.markRead();
        return notification;
    }

    @Transactional
    public void markAllRead(String customerId) {
        repository.findByCustomerIdAndReadAtIsNull(customerId).forEach(FinancialNotification::markRead);
    }
}
