package com.ryanbondoc.fintech.payment.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import com.ryanbondoc.fintech.payment.domain.FinancialNotification;
import com.ryanbondoc.fintech.payment.domain.Payment;
import com.ryanbondoc.fintech.payment.domain.PaymentProvider;
import com.ryanbondoc.fintech.payment.repository.FinancialNotificationRepository;

@ExtendWith(MockitoExtension.class)
class FinancialNotificationServiceTest {
    @Mock FinancialNotificationRepository repository;
    private FinancialNotificationService service;

    @BeforeEach
    void init() { service = new FinancialNotificationService(repository); }

    private Payment succeededPayment(String customerId) {
        Payment payment = new Payment(customerId, new BigDecimal("42.00"), "PHP",
                "Demo purchase", PaymentProvider.STRIPE);
        payment.markSucceeded();
        return payment;
    }

    @Test
    void verifiedPaymentCreatesOneScopedNotification() {
        Payment payment = succeededPayment("customer-one");
        service.recordTerminalPayment(payment);
        var captor = org.mockito.ArgumentCaptor.forClass(FinancialNotification.class);
        verify(repository).save(captor.capture());
        var notification = captor.getValue();
        assertEquals("customer-one", notification.getCustomerId());
        assertEquals(payment.getId(), notification.getPaymentId());
        assertEquals("PAYMENT_SUCCEEDED", notification.getEventType());
        assertTrue(notification.getMessage().contains("PHP 42.00"));
        assertNull(notification.getReadAt());
    }

    @Test
    void duplicatePaymentEventDoesNotProduceSecondNotification() {
        Payment payment = succeededPayment("customer-one");
        when(repository.existsByPaymentIdAndEventType(payment.getId(), "PAYMENT_SUCCEEDED")).thenReturn(true);
        service.recordTerminalPayment(payment);
        verify(repository, never()).save(any());
    }

    @Test
    void pendingCheckoutCannotProduceSuccessNotification() {
        Payment payment = new Payment("customer-one", new BigDecimal("42.00"), "PHP",
                "Demo purchase", PaymentProvider.STRIPE);
        assertThrows(IllegalArgumentException.class, () -> service.recordTerminalPayment(payment));
        verify(repository, never()).save(any());
    }

    @Test
    void queriesAreRestrictedToAuthenticatedCustomer() {
        service.list("customer-one", 20);
        verify(repository).findByCustomerIdOrderByCreatedAtDesc(eq("customer-one"), any(Pageable.class));
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ResponseStatusException.class,
                () -> service.list("customer-one", 101)).getStatusCode());
    }

    @Test
    void anotherCustomersNotificationIsNotReadableOrMutable() {
        UUID id = UUID.randomUUID();
        when(repository.findByIdAndCustomerId(id, "customer-one")).thenReturn(Optional.empty());
        var error = assertThrows(ResponseStatusException.class, () -> service.markRead("customer-one", id));
        assertEquals(HttpStatus.NOT_FOUND, error.getStatusCode());
        verify(repository, never()).save(any());
    }

    @Test
    void markingReadIsIdempotent() {
        FinancialNotification notification = new FinancialNotification(succeededPayment("customer-one"));
        when(repository.findByIdAndCustomerId(notification.getId(), "customer-one"))
                .thenReturn(Optional.of(notification));
        service.markRead("customer-one", notification.getId());
        var first = notification.getReadAt();
        service.markRead("customer-one", notification.getId());
        assertNotNull(first);
        assertEquals(first, notification.getReadAt());
    }

    @Test
    void markAllReadUpdatesOnlyCurrentCustomersUnreadNotifications() {
        var notification = new FinancialNotification(succeededPayment("customer-one"));
        when(repository.findByCustomerIdAndReadAtIsNull("customer-one"))
                .thenReturn(List.of(notification));
        service.markAllRead("customer-one");
        assertNotNull(notification.getReadAt());
        verify(repository).findByCustomerIdAndReadAtIsNull("customer-one");
    }
}
