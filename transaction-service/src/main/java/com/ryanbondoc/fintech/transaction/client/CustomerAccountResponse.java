package com.ryanbondoc.fintech.transaction.client;

import java.math.BigDecimal;
import java.util.UUID;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/** Customer-scoped account projection returned by Account Service. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record CustomerAccountResponse(
        UUID id,
        String name,
        String currency,
        BigDecimal balance,
        String status) {
}
