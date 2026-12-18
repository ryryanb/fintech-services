package com.ryanbondoc.fintech.payment.domain;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.*;

@Entity
@Table(name = "financial_notifications", uniqueConstraints = @UniqueConstraint(
        name = "uq_notification_payment_event", columnNames = {"payment_id", "event_type"}))
public class FinancialNotification {
    @Id
    private UUID id = UUID.randomUUID();
    @Column(name = "customer_id", nullable = false, length = 100)
    private String customerId;
    @Column(name = "payment_id", nullable = false)
    private UUID paymentId;
    @Column(name = "event_type", nullable = false, length = 40)
    private String eventType;
    @Column(nullable = false, length = 120)
    private String title;
    @Column(nullable = false, length = 300)
    private String message;
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();
    @Column(name = "read_at")
    private Instant readAt;

    protected FinancialNotification() { }

    public FinancialNotification(Payment payment) {
        if (payment.getStatus() == PaymentStatus.PENDING) {
            throw new IllegalArgumentException("Only verified terminal payment events may produce notifications.");
        }
        customerId = payment.getCustomerId();
        paymentId = payment.getId();
        eventType = "PAYMENT_" + payment.getStatus().name();
        title = switch (payment.getStatus()) {
            case SUCCEEDED -> "Payment completed";
            case FAILED -> "Payment failed";
            case CANCELLED -> "Payment cancelled";
            default -> throw new IllegalArgumentException("Unsupported payment status");
        };
        String amount = payment.getCurrency() + " " + payment.getAmount().toPlainString();
        message = switch (payment.getStatus()) {
            case SUCCEEDED -> "Your " + amount + " payment was confirmed.";
            case FAILED -> "Your " + amount + " payment was not completed.";
            case CANCELLED -> "Your " + amount + " payment checkout expired or was cancelled.";
            default -> throw new IllegalArgumentException("Unsupported payment status");
        };
    }

    public void markRead() {
        if (readAt == null) readAt = Instant.now();
    }
    public UUID getId() { return id; }
    public String getCustomerId() { return customerId; }
    public UUID getPaymentId() { return paymentId; }
    public String getEventType() { return eventType; }
    public String getTitle() { return title; }
    public String getMessage() { return message; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getReadAt() { return readAt; }
}
