package com.ryanbondoc.fintech.payment.service;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.ryanbondoc.fintech.payment.api.CheckoutResponse;
import com.ryanbondoc.fintech.payment.api.CreateCheckoutRequest;
import com.ryanbondoc.fintech.payment.domain.Payment;
import com.ryanbondoc.fintech.payment.domain.PaymentProvider;
import com.ryanbondoc.fintech.payment.domain.PaymentStatus;
import com.ryanbondoc.fintech.payment.paypal.PayPalCheckoutGateway;
import com.ryanbondoc.fintech.payment.repository.PaymentRepository;
import com.ryanbondoc.fintech.payment.stripe.CheckoutGateway;
import com.ryanbondoc.fintech.payment.stripe.CheckoutSessionDetails;

@Service
public class PaymentService {
    private final PaymentRepository paymentRepository;
    private final CheckoutGateway stripeCheckoutGateway;
    private final CheckoutGateway paypalCheckoutGateway;
    private final PayPalCheckoutGateway paypalGateway;
    private final FinancialNotificationService notificationService;

    public PaymentService(
            PaymentRepository paymentRepository,
            @org.springframework.beans.factory.annotation.Qualifier("stripeCheckoutGateway") CheckoutGateway stripeCheckoutGateway,
            @org.springframework.beans.factory.annotation.Qualifier("paypalCheckoutGateway") CheckoutGateway paypalCheckoutGateway,
            PayPalCheckoutGateway paypalGateway,
            FinancialNotificationService notificationService) {
        this.paymentRepository = paymentRepository;
        this.stripeCheckoutGateway = stripeCheckoutGateway;
        this.paypalCheckoutGateway = paypalCheckoutGateway;
        this.paypalGateway = paypalGateway;
        this.notificationService = notificationService;
    }

    private CheckoutGateway gatewayFor(PaymentProvider provider) {
        return switch (provider) {
            case STRIPE -> stripeCheckoutGateway;
            case PAYPAL -> paypalCheckoutGateway;
        };
    }

    @Transactional
    public CheckoutResponse capturePayPalPayment(UUID paymentId, String customerId, String approvedOrderId) {
        Payment payment = paymentRepository.findByIdAndCustomerId(paymentId, customerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Payment not found."));
        if (payment.getProvider() != PaymentProvider.PAYPAL || payment.getPaypalOrderId() == null
                || !payment.getPaypalOrderId().equals(approvedOrderId)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "PayPal order does not match this payment.");
        }
        if (payment.getStatus() == PaymentStatus.SUCCEEDED) return toResponse(payment);
        if (payment.getStatus() != PaymentStatus.PENDING) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Payment is not pending.");
        }
        PayPalCheckoutGateway.CapturedPayPalPayment capture = paypalGateway.captureOrder(approvedOrderId);
        boolean matches = approvedOrderId.equals(capture.orderId())
                && payment.getAmount().compareTo(new BigDecimal(capture.amount())) == 0
                && payment.getCurrency().equalsIgnoreCase(capture.currency())
                && capture.captureId() != null && !capture.captureId().isBlank();
        if (!matches) throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                "PayPal capture details did not match the original payment.");
        payment.markSucceeded();
        payment = paymentRepository.save(payment);
        notificationService.recordTerminalPayment(payment);
        return toResponse(payment);
    }

    @Transactional
    public void updateStripePaymentStatus(UUID paymentId, String stripeSessionId, PaymentStatus newStatus) {
        if (newStatus != PaymentStatus.SUCCEEDED && newStatus != PaymentStatus.FAILED
                && newStatus != PaymentStatus.CANCELLED) {
            throw new IllegalArgumentException("Stripe webhook status must be a terminal payment status.");
        }
        Payment payment = paymentRepository.findById(paymentId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Payment not found."));
        if (payment.getProvider() != PaymentProvider.STRIPE || payment.getStripeSessionId() == null
                || !payment.getStripeSessionId().equals(stripeSessionId)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Stripe session does not match this payment.");
        }

        // Provider events may be delivered more than once or out of order.
        // Only a pending payment may transition; terminal states are never overwritten.
        if (payment.getStatus() != PaymentStatus.PENDING) return;

        switch (newStatus) {
            case SUCCEEDED -> payment.markSucceeded();
            case FAILED -> payment.markFailed();
            case CANCELLED -> payment.markCancelled();
            default -> throw new IllegalArgumentException("Unsupported terminal payment status.");
        }
        paymentRepository.save(payment);
        notificationService.recordTerminalPayment(payment);
    }

    @Transactional
    public void markStripePaymentSucceeded(UUID paymentId, String stripeSessionId) {
        updateStripePaymentStatus(paymentId, stripeSessionId, PaymentStatus.SUCCEEDED);
    }

    @Transactional(readOnly = true)
    public CheckoutResponse getPayment(UUID paymentId, String customerId) {
        Payment payment = paymentRepository.findByIdAndCustomerId(paymentId, customerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Payment not found."));
        return toResponse(payment);
    }

    private CheckoutResponse toResponse(Payment payment) {
        return new CheckoutResponse(payment.getId(), payment.getAmount(), payment.getCurrency(),
                payment.getDescription(), payment.getProvider(), payment.getStatus(),
                payment.getCheckoutUrl(), payment.getCreatedAt());
    }

    public CheckoutResponse initiateCheckout(String customerId, CreateCheckoutRequest request, String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank() || idempotencyKey.length() > 128) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Idempotency-Key must contain between 1 and 128 characters.");
        }

        String currency = request.normalizedCurrency();
        String description = request.description().trim();
        PaymentProvider provider = request.normalizedProvider();
        String fingerprint = fingerprint(request.amount(), currency, description, provider);

        // Reserve the customer/key pair in its own committed database transaction.
        // PostgreSQL's unique index serializes concurrent requests using the same key.
        Payment candidate = new Payment(customerId, request.amount(), currency, description, provider);
        paymentRepository.insertIfAbsent(candidate.getId(), customerId, request.amount(), currency,
                description, provider.name(), idempotencyKey, fingerprint);

        Payment payment = paymentRepository.findByCustomerIdAndIdempotencyKey(customerId, idempotencyKey)
                .orElseThrow(() -> new IllegalStateException("Unable to reserve payment idempotency key."));

        if (!fingerprint.equals(payment.getRequestFingerprint())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Idempotency-Key has already been used with different payment details.");
        }
        if (payment.getCheckoutUrl() != null && !payment.getCheckoutUrl().isBlank()) {
            return toResponse(payment);
        }
        if (payment.getStatus() != PaymentStatus.PENDING) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "The original checkout request did not complete. Use a new Idempotency-Key to start a new payment.");
        }

        // Provider calls happen after the payment row is committed. If a network
        // timeout occurs after the provider creates a session, retrying uses the same
        // payment UUID as the provider idempotency key and safely recovers that session.
        final CheckoutSessionDetails session = gatewayFor(payment.getProvider()).createSession(payment);

        payment.attachCheckoutDetails(session.sessionId(), session.checkoutUrl());
        payment = paymentRepository.save(payment);
        return toResponse(payment);
    }

    private String fingerprint(BigDecimal amount, String currency, String description, PaymentProvider provider) {
        String canonical = amount.stripTrailingZeros().toPlainString() + "|" + currency + "|"
                + description + "|" + provider.name();
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable.", exception);
        }
    }
}