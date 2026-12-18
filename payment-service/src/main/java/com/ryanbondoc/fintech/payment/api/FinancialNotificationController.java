package com.ryanbondoc.fintech.payment.api;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;

import com.ryanbondoc.fintech.payment.domain.FinancialNotification;
import com.ryanbondoc.fintech.payment.service.FinancialNotificationService;

@RestController
@RequestMapping("/api/notifications")
public class FinancialNotificationController {
    private final FinancialNotificationService notifications;

    public FinancialNotificationController(FinancialNotificationService notifications) {
        this.notifications = notifications;
    }

    public record NotificationResponse(UUID id, UUID paymentId, String eventType, String title,
                                       String message, Instant createdAt, Instant readAt) {
        static NotificationResponse of(FinancialNotification value) {
            return new NotificationResponse(value.getId(), value.getPaymentId(), value.getEventType(),
                    value.getTitle(), value.getMessage(), value.getCreatedAt(), value.getReadAt());
        }
    }

    private static String customerId(JwtAuthenticationToken authentication) {
        String value = authentication.getToken().getClaimAsString("customerId");
        if (value == null || value.isBlank()) {
            throw new org.springframework.security.access.AccessDeniedException("Missing customer identity");
        }
        return value;
    }

    @GetMapping
    public List<NotificationResponse> list(@RequestParam(defaultValue = "50") int limit,
                                            JwtAuthenticationToken authentication) {
        return notifications.list(customerId(authentication), limit).stream().map(NotificationResponse::of).toList();
    }

    @GetMapping("/unread-count")
    public Map<String, Long> unreadCount(JwtAuthenticationToken authentication) {
        return Map.of("count", notifications.unreadCount(customerId(authentication)));
    }

    @PatchMapping("/{notificationId}/read")
    public NotificationResponse markRead(@PathVariable UUID notificationId, JwtAuthenticationToken authentication) {
        return NotificationResponse.of(notifications.markRead(customerId(authentication), notificationId));
    }

    @PostMapping("/read-all")
    public ResponseEntity<Void> markAllRead(JwtAuthenticationToken authentication) {
        notifications.markAllRead(customerId(authentication));
        return ResponseEntity.noContent().build();
    }
}
