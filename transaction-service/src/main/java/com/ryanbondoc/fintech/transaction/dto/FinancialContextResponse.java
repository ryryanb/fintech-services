package com.ryanbondoc.fintech.transaction.dto;

import java.time.OffsetDateTime;
import java.util.List;
import com.ryanbondoc.fintech.transaction.client.CustomerAccountResponse;

/** Snapshot sourced from customer-scoped Account and Transaction Services. */
public record FinancialContextResponse(
        int periodDays,
        int transactionCount,
        boolean truncated,
        List<TransactionResponse> transactions,
        List<CustomerAccountResponse> accounts,
        OffsetDateTime generatedAt,
        OffsetDateTime periodStart,
        String transactionSource,
        String accountSource) {
}
