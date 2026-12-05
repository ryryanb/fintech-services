package com.ryanbondoc.fintech.transaction.service.impl;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ryanbondoc.fintech.transaction.client.AccountServiceClient;
import com.ryanbondoc.fintech.transaction.dto.TransactionRequest;
import com.ryanbondoc.fintech.transaction.dto.FinancialContextResponse;
import com.ryanbondoc.fintech.transaction.client.CustomerAccountResponse;
import com.ryanbondoc.fintech.transaction.dto.PlaidTransactionImportRequest;
import com.ryanbondoc.fintech.transaction.dto.PlaidTransactionImportResponse;
import com.ryanbondoc.fintech.transaction.dto.TransactionResponse;
import com.ryanbondoc.fintech.transaction.entity.FinancialTransaction;
import com.ryanbondoc.fintech.transaction.entity.TransactionCategory;
import com.ryanbondoc.fintech.transaction.entity.TransactionStatus;
import com.ryanbondoc.fintech.transaction.entity.TransactionDirection;
import com.ryanbondoc.fintech.transaction.entity.TransactionType;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import com.ryanbondoc.fintech.transaction.exception.AccountNotFoundException;
import com.ryanbondoc.fintech.transaction.exception.InvalidSpendingCategoryException;
import com.ryanbondoc.fintech.transaction.exception.TransactionNotFoundException;
import com.ryanbondoc.fintech.transaction.repository.FinancialTransactionRepository;
import com.ryanbondoc.fintech.transaction.repository.SpendingCategoryRepository;
import com.ryanbondoc.fintech.transaction.security.TransactionAuthorizationService;
import com.ryanbondoc.fintech.transaction.service.FinancialTransactionService;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
@Transactional
public class FinancialTransactionServiceImpl
                implements FinancialTransactionService {

        private final FinancialTransactionRepository transactionRepository;
        private final AccountServiceClient accountServiceClient;
        private final TransactionAuthorizationService transactionAuthorizationService;
        private final SpendingCategoryRepository spendingCategoryRepository;

        @Override
        @Transactional(readOnly = true)
        public List<TransactionResponse> getTransactions(UUID accountId, Authentication authentication) {

                transactionAuthorizationService.authorizeAccountAccess(accountId, authentication);

                return transactionRepository
                                .findByAccountIdOrderByTransactionDateDesc(accountId)
                                .stream()
                                .map(this::toResponse)
                                .toList();
        }

        @Override
        public TransactionResponse createTransaction(
                        TransactionRequest request, Authentication authentication) {

                UUID accountId = request.accountId();

                String bearerToken = extractBearerToken(authentication);

                if (!accountServiceClient.accountExists(accountId, bearerToken)) {
                        throw new AccountNotFoundException(accountId);
                }

                transactionAuthorizationService.authorizeAccountAccess(
                                accountId,
                                authentication);

                String category = resolveCategory(request, authentication);

                FinancialTransaction transaction = FinancialTransaction.builder()
                                .accountId(accountId)
                                .type(request.type())
                                .direction(request.direction())
                                .amount(request.amount())
                                .currency(request.currency())
                                .merchant(request.merchant())
                                .category(category)
                                .categoryManuallySet(request.category() != null && !request.category().isBlank())
                                .description(request.description())
                                .status(TransactionStatus.COMPLETED)
                                .transactionDate(
                                                request.transactionDate() != null
                                                                ? request.transactionDate()
                                                                : OffsetDateTime.now())
                                .build();

                FinancialTransaction saved = transactionRepository.save(transaction);

                return toResponse(saved);
        }



        @Override
        public PlaidTransactionImportResponse importPlaidTransactions(
                        PlaidTransactionImportRequest request, Authentication authentication) {
                int added = 0;
                int updated = 0;
                int removed = 0;
                for (PlaidTransactionImportRequest.ImportedTransaction imported : request.added()) {
                        boolean existed = upsertPlaidTransaction(imported, authentication);
                        if (existed) updated++; else added++;
                }
                for (PlaidTransactionImportRequest.ImportedTransaction imported : request.modified()) {
                        boolean existed = upsertPlaidTransaction(imported, authentication);
                        if (existed) updated++; else added++;
                }
                for (String providerId : request.removed()) {
                        FinancialTransaction existing = transactionRepository.findByProviderTransactionId(providerId).orElse(null);
                        if (existing != null) {
                                transactionAuthorizationService.authorizeAccountAccess(existing.getAccountId(), authentication);
                                transactionRepository.delete(existing);
                                removed++;
                        }
                }
                return new PlaidTransactionImportResponse(added, updated, removed);
        }

        private boolean upsertPlaidTransaction(
                        PlaidTransactionImportRequest.ImportedTransaction imported, Authentication authentication) {
                transactionAuthorizationService.authorizeAccountAccess(imported.accountId(), authentication);
                FinancialTransaction transaction = transactionRepository
                                .findByProviderTransactionId(imported.providerTransactionId())
                                .orElseGet(FinancialTransaction::new);
                boolean existed = transaction.getId() != null;
                if (existed) {
                        transactionAuthorizationService.authorizeAccountAccess(transaction.getAccountId(), authentication);
                }
                BigDecimal signedAmount = imported.amount();
                TransactionDirection direction = signedAmount.signum() < 0
                                ? TransactionDirection.CREDIT : TransactionDirection.DEBIT;
                TransactionType type = direction == TransactionDirection.CREDIT
                                ? TransactionType.DEPOSIT : TransactionType.PAYMENT;
                // Preserve an existing category during provider updates so a user's
                // manual correction is not silently overwritten by a later sync.
                String category = existed && transaction.isCategoryManuallySet()
                                        ? transaction.getCategory()
                                        : java.util.Optional.ofNullable(
                                                        TransactionCategorizer.fromProviderCategory(imported.category()))
                                                .orElseGet(() -> TransactionCategorizer.categorize(
                                                        imported.merchant(), imported.name(), type, direction))
                                                .name();
                transaction.setProviderTransactionId(imported.providerTransactionId());
                transaction.setAccountId(imported.accountId());
                transaction.setType(type);
                transaction.setDirection(direction);
                transaction.setAmount(signedAmount.abs());
                transaction.setCurrency(imported.currency().toUpperCase(java.util.Locale.ROOT));
                transaction.setDescription(imported.name());
                transaction.setMerchant(imported.merchant());
                transaction.setCategory(category);
                transaction.setStatus(imported.pending() ? TransactionStatus.PENDING : TransactionStatus.COMPLETED);
                transaction.setTransactionDate(imported.transactionDate());
                transactionRepository.save(transaction);
                return existed;
        }


        @Override
        @Transactional(readOnly = true)
        public FinancialContextResponse getFinancialContext(int periodDays, int limit, Authentication authentication) {
                if (periodDays < 1 || periodDays > 365 || limit < 1 || limit > 500) {
                        throw new IllegalArgumentException("days must be 1-365 and limit must be 1-500");
                }
                String bearerToken = extractBearerToken(authentication);
                List<CustomerAccountResponse> accounts = accountServiceClient.getCustomerAccounts(bearerToken)
                                .stream().filter(account -> account.id() != null).toList();
                List<UUID> accountIds = accounts.stream().map(CustomerAccountResponse::id).toList();
                OffsetDateTime generatedAt = OffsetDateTime.now(java.time.ZoneOffset.UTC);
                OffsetDateTime from = generatedAt.minusDays(periodDays);
                if (accountIds.isEmpty()) {
                        return new FinancialContextResponse(periodDays, 0, false, List.of(),
                                        accounts, generatedAt, from, "Transaction Service", "Account Service");
                }
                List<FinancialTransaction> recent = transactionRepository
                                .findByAccountIdInAndTransactionDateGreaterThanEqualOrderByTransactionDateDesc(accountIds, from);
                boolean truncated = recent.size() > limit;
                List<TransactionResponse> transactions = recent.stream().limit(limit).map(this::toResponse).toList();
                return new FinancialContextResponse(periodDays, transactions.size(), truncated,
                                transactions, accounts, generatedAt, from, "Transaction Service", "Account Service");
        }

        private String resolveCategory(TransactionRequest request, Authentication authentication) {
                if (request.category() == null || request.category().isBlank()) {
                        return TransactionCategorizer.categorize(
                                        request.merchant(),
                                        request.description(),
                                        request.type(),
                                        request.direction()).name();
                }

                String category = request.category().trim().replaceAll("\\s+", " ");
                try {
                        return TransactionCategory.valueOf(category.toUpperCase(java.util.Locale.ROOT)).name();
                } catch (IllegalArgumentException ignored) {
                        // Custom categories are scoped to the authenticated customer.
                }

                if (!(authentication instanceof JwtAuthenticationToken jwtAuthentication)) {
                        throw new AccessDeniedException("Invalid authentication");
                }
                String customerIdValue = jwtAuthentication.getToken().getClaimAsString("customerId");
                if (customerIdValue == null || customerIdValue.isBlank()) {
                        throw new AccessDeniedException("Missing customerId claim");
                }
                UUID customerId;
                try {
                        customerId = UUID.fromString(customerIdValue);
                } catch (IllegalArgumentException exception) {
                        throw new AccessDeniedException("Invalid customerId claim", exception);
                }
                if (!spendingCategoryRepository.existsByCustomerIdAndNameIgnoreCase(customerId, category)) {
                        throw new InvalidSpendingCategoryException("Choose a built-in category or create a custom category first");
                }
                return category;
        }

        private TransactionResponse toResponse(
                        FinancialTransaction transaction) {

                return new TransactionResponse(
                                transaction.getId(),
                                transaction.getAccountId(),
                                transaction.getType(),
                                transaction.getDirection(),
                                transaction.getAmount(),
                                transaction.getCurrency(),
                                transaction.getMerchant(),
                                transaction.getCategory(),
                                transaction.getDescription(),
                                transaction.getStatus(),

                                transaction.getTransactionDate());
        }

        @Override
        @Transactional(readOnly = true)
        public TransactionResponse getTransaction(UUID transactionId, Authentication authentication) {

                FinancialTransaction transaction = transactionRepository.findById(transactionId)
                                .orElseThrow(() -> new TransactionNotFoundException(transactionId));

                transactionAuthorizationService.authorizeTransactionAccess(
                                transaction,
                                authentication);

                return toResponse(transaction);
        }

        private String extractBearerToken(
                        Authentication authentication) {

                if (!(authentication instanceof JwtAuthenticationToken jwtAuthentication)) {
                        throw new AccessDeniedException("Invalid authentication");
                }

                return "Bearer " + jwtAuthentication.getToken().getTokenValue();
        }

}