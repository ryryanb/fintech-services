package com.ryanbondoc.fintech.transaction.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import com.ryanbondoc.fintech.transaction.client.AccountServiceClient;
import com.ryanbondoc.fintech.transaction.dto.TransactionRequest;
import com.ryanbondoc.fintech.transaction.dto.PlaidTransactionImportRequest;
import com.ryanbondoc.fintech.transaction.dto.TransactionResponse;
import com.ryanbondoc.fintech.transaction.entity.FinancialTransaction;
import com.ryanbondoc.fintech.transaction.entity.TransactionDirection;
import com.ryanbondoc.fintech.transaction.entity.TransactionStatus;
import com.ryanbondoc.fintech.transaction.entity.TransactionType;
import com.ryanbondoc.fintech.transaction.exception.AccountAccessDeniedException;
import com.ryanbondoc.fintech.transaction.exception.AccountNotFoundException;
import com.ryanbondoc.fintech.transaction.exception.TransactionNotFoundException;
import com.ryanbondoc.fintech.transaction.repository.FinancialTransactionRepository;
import com.ryanbondoc.fintech.transaction.repository.SpendingCategoryRepository;
import com.ryanbondoc.fintech.transaction.security.TransactionAuthorizationService;

@ExtendWith(MockitoExtension.class)
class FinancialTransactionServiceImplTest {

        @Mock
        private FinancialTransactionRepository transactionRepository;

        @Mock
        private AccountServiceClient accountServiceClient;

        @Mock
        private TransactionAuthorizationService transactionAuthorizationService;

        @Mock
        private SpendingCategoryRepository spendingCategoryRepository;

        /*
         * @Mock
         * private Authentication authentication;
         */

        @Mock
        private JwtAuthenticationToken authentication;

        private static final String BEARER_TOKEN = "Bearer test-token";

        @InjectMocks
        private FinancialTransactionServiceImpl transactionService;

        @Test
        void shouldReturnTransactionsForAccount() {
                UUID accountId = UUID.randomUUID();

                FinancialTransaction transaction = FinancialTransaction.builder()
                                .id(UUID.randomUUID())
                                .accountId(accountId)
                                .type(TransactionType.PAYMENT)
                                .direction(TransactionDirection.DEBIT)
                                .amount(new BigDecimal("1250.00"))
                                .currency("PHP")
                                .description("Utility payment")
                                .status(TransactionStatus.COMPLETED)
                                .transactionDate(OffsetDateTime.now())
                                .build();

                when(transactionRepository
                                .findByAccountIdOrderByTransactionDateDesc(accountId))
                                .thenReturn(List.of(transaction));

                List<TransactionResponse> result = transactionService.getTransactions(accountId, authentication);

                assertThat(result).hasSize(1);
                assertThat(result.get(0).accountId()).isEqualTo(accountId);
                assertThat(result.get(0).amount())
                                .isEqualByComparingTo("1250.00");
        }

        @Test
        void shouldReturnEmptyListWhenAccountHasNoTransactions() {
                UUID accountId = UUID.randomUUID();

                when(transactionRepository
                                .findByAccountIdOrderByTransactionDateDesc(accountId))
                                .thenReturn(List.of());

                List<TransactionResponse> result = transactionService.getTransactions(accountId, authentication);

                assertThat(result).isEmpty();
        }

        @Test
        void shouldCreateTransaction() {

                UUID accountId = UUID.randomUUID();
                UUID transactionId = UUID.randomUUID();

                JwtAuthenticationToken authentication = createAuthentication();

                String bearerToken = "Bearer " + authentication.getToken().getTokenValue();

                when(accountServiceClient.accountExists(
                                eq(accountId),
                                eq(bearerToken)))
                                .thenReturn(true);

                OffsetDateTime transactionDate = OffsetDateTime.parse("2026-09-08T14:30:00Z");

                TransactionRequest request = new TransactionRequest(
                                accountId,
                                TransactionType.PAYMENT,
                                TransactionDirection.DEBIT,
                                new BigDecimal("1250.00"),
                                "PHP",
                                "Utility payment",
                                "merchant",
                                "FEES",
                                transactionDate);

                FinancialTransaction savedTransaction = FinancialTransaction.builder()
                                .id(transactionId)
                                .accountId(accountId)
                                .type(TransactionType.PAYMENT)
                                .direction(TransactionDirection.DEBIT)
                                .amount(new BigDecimal("1250.00"))
                                .currency("PHP")
                                .description("Utility payment")
                                .status(TransactionStatus.COMPLETED)
                                .transactionDate(transactionDate)
                                .build();

                when(transactionRepository.save(any(FinancialTransaction.class)))
                                .thenReturn(savedTransaction);

                TransactionResponse result = transactionService.createTransaction(request, authentication);

                assertThat(result.id()).isEqualTo(transactionId);
                assertThat(result.accountId()).isEqualTo(accountId);
                assertThat(result.type()).isEqualTo(TransactionType.PAYMENT);
                assertThat(result.direction()).isEqualTo(TransactionDirection.DEBIT);
                assertThat(result.amount())
                                .isEqualByComparingTo("1250.00");
                assertThat(result.currency()).isEqualTo("PHP");
                assertThat(result.description()).isEqualTo("Utility payment");
                assertThat(result.status())
                                .isEqualTo(TransactionStatus.COMPLETED);
                assertThat(result.transactionDate())
                                .isEqualTo(transactionDate);
        }

        @Test
        void shouldAutomaticallyCategorizeTransactionWhenCategoryIsOmitted() {
                UUID accountId = UUID.randomUUID();
                JwtAuthenticationToken authentication = createAuthentication();
                String bearerToken = "Bearer " + authentication.getToken().getTokenValue();

                when(accountServiceClient.accountExists(eq(accountId), eq(bearerToken))).thenReturn(true);

                TransactionRequest request = new TransactionRequest(
                                accountId,
                                TransactionType.PAYMENT,
                                TransactionDirection.DEBIT,
                                new BigDecimal("1250.00"),
                                "PHP",
                                "Weekly groceries",
                                "SM Supermarket",
                                null,
                                null);

                when(transactionRepository.save(any(FinancialTransaction.class)))
                                .thenAnswer(invocation -> {
                                        FinancialTransaction transaction = invocation.getArgument(0);
                                        transaction.setId(UUID.randomUUID());
                                        return transaction;
                                });

                TransactionResponse result = transactionService.createTransaction(request, authentication);

                assertThat(result.category()).isEqualTo("GROCERIES");
        }

        @Test
        void shouldUseCurrentTimeWhenTransactionDateIsNotProvided() {

                UUID accountId = UUID.randomUUID();

                JwtAuthenticationToken authentication = createAuthentication();

                String bearerToken = "Bearer " + authentication.getToken().getTokenValue();

                when(accountServiceClient.accountExists(
                                eq(accountId),
                                eq(bearerToken)))
                                .thenReturn(true);

                TransactionRequest request = new TransactionRequest(
                                accountId,
                                TransactionType.DEPOSIT,
                                TransactionDirection.CREDIT,
                                new BigDecimal("5000.00"),
                                "PHP",
                                "Cash deposit",
                                "merchant",
                                "FEES",
                                null);

                when(transactionRepository.save(any(FinancialTransaction.class)))
                                .thenAnswer(invocation -> invocation.getArgument(0));

                OffsetDateTime before = OffsetDateTime.now();

                TransactionResponse result = transactionService.createTransaction(request, authentication);

                OffsetDateTime after = OffsetDateTime.now();

                assertThat(result.transactionDate())
                                .isBetween(before, after);

                assertThat(result.status())
                                .isEqualTo(TransactionStatus.COMPLETED);
        }

        @Test
        void shouldPersistTransactionWithCompletedStatus() {

                UUID accountId = UUID.randomUUID();

                JwtAuthenticationToken authentication = createAuthentication();

                String bearerToken = "Bearer " + authentication.getToken().getTokenValue();

                when(accountServiceClient.accountExists(
                                eq(accountId),
                                eq(bearerToken)))
                                .thenReturn(true);

                TransactionRequest request = new TransactionRequest(
                                accountId,
                                TransactionType.TRANSFER,
                                TransactionDirection.DEBIT,
                                new BigDecimal("1500.00"),
                                "PHP",
                                "Transfer to savings",
                                "merchant",
                                "FEES",
                                null);

                when(transactionRepository.save(any(FinancialTransaction.class)))
                                .thenAnswer(invocation -> {
                                        FinancialTransaction transaction = invocation.getArgument(0);

                                        transaction.setId(UUID.randomUUID());
                                        return transaction;
                                });

                transactionService.createTransaction(request, authentication);

                ArgumentCaptor<FinancialTransaction> captor = ArgumentCaptor.forClass(FinancialTransaction.class);

                verify(transactionRepository).save(captor.capture());

                FinancialTransaction persisted = captor.getValue();

                assertThat(persisted.getAccountId()).isEqualTo(accountId);
                assertThat(persisted.getType())
                                .isEqualTo(TransactionType.TRANSFER);
                assertThat(persisted.getDirection())
                                .isEqualTo(TransactionDirection.DEBIT);
                assertThat(persisted.getAmount())
                                .isEqualByComparingTo("1500.00");
                assertThat(persisted.getCurrency()).isEqualTo("PHP");
                assertThat(persisted.getStatus())
                                .isEqualTo(TransactionStatus.COMPLETED);
        }

        @Test
        void shouldAssociateTransactionWithExistingAccount() {

                UUID accountId = UUID.randomUUID();
                UUID transactionId = UUID.randomUUID();

                OffsetDateTime transactionDate = OffsetDateTime.parse("2026-09-08T14:30:00Z");

                TransactionRequest request = new TransactionRequest(
                                accountId,
                                TransactionType.PAYMENT,
                                TransactionDirection.DEBIT,
                                new BigDecimal("1250.00"),
                                "PHP",
                                "Utility payment",
                                "merchant",
                                "FEES",
                                transactionDate);

                FinancialTransaction savedTransaction = FinancialTransaction.builder()
                                .id(transactionId)
                                .accountId(accountId)
                                .type(TransactionType.PAYMENT)
                                .direction(TransactionDirection.DEBIT)
                                .amount(new BigDecimal("1250.00"))
                                .currency("PHP")
                                .description("Utility payment")
                                .status(TransactionStatus.COMPLETED)
                                .transactionDate(transactionDate)
                                .build();

                JwtAuthenticationToken authentication = createAuthentication();

                String bearerToken = "Bearer " + authentication.getToken().getTokenValue();

                when(accountServiceClient.accountExists(
                                eq(accountId),
                                eq(bearerToken)))
                                .thenReturn(true);

                when(transactionRepository.save(any(FinancialTransaction.class)))
                                .thenReturn(savedTransaction);

                TransactionResponse result = transactionService.createTransaction(request, authentication);

                assertThat(result.accountId())
                                .isEqualTo(accountId);

                verify(accountServiceClient)
                                .accountExists(accountId, bearerToken);

                verify(transactionRepository)
                                .save(any(FinancialTransaction.class));

        }

        @Test
        void shouldRejectTransactionWhenAccountDoesNotExist() {

                UUID accountId = UUID.randomUUID();

                TransactionRequest request = new TransactionRequest(
                                accountId,
                                TransactionType.PAYMENT,
                                TransactionDirection.DEBIT,
                                new BigDecimal("1250.00"),
                                "PHP",
                                "Utility payment",
                                "merchant",
                                "FEES",
                                null);

                JwtAuthenticationToken authentication = createAuthentication();

                String bearerToken = "Bearer " + authentication.getToken().getTokenValue();

                when(accountServiceClient.accountExists(
                                eq(accountId),
                                eq(bearerToken)))
                                .thenReturn(false);

                assertThatThrownBy(() -> transactionService.createTransaction(
                                request,
                                authentication))
                                .isInstanceOf(AccountNotFoundException.class);

                verify(accountServiceClient)
                                .accountExists(accountId, bearerToken);

                verify(transactionRepository, never())
                                .save(any(FinancialTransaction.class));

        }

        @Test
        void shouldGetTransactionById() {

                UUID transactionId = UUID.randomUUID();
                UUID accountId = UUID.randomUUID();

                OffsetDateTime transactionDate = OffsetDateTime.parse("2026-09-09T14:30:00Z");

                FinancialTransaction transaction = FinancialTransaction.builder()
                                .id(transactionId)
                                .accountId(accountId)
                                .type(TransactionType.PAYMENT)
                                .direction(TransactionDirection.DEBIT)
                                .amount(new BigDecimal("1250.00"))
                                .currency("PHP")
                                .merchant("SM Supermarket")
                                .category("GROCERIES")
                                .description("Weekly groceries")
                                .status(TransactionStatus.COMPLETED)
                                .transactionDate(transactionDate)
                                .build();

                when(transactionRepository.findById(transactionId))
                                .thenReturn(Optional.of(transaction));

                Authentication authentication = org.mockito.Mockito.mock(Authentication.class);

                doNothing().when(transactionAuthorizationService)
                                .authorizeTransactionAccess(
                                                eq(transaction),
                                                eq(authentication));
                TransactionResponse result = transactionService.getTransaction(transactionId, authentication);

                assertThat(result.id()).isEqualTo(transactionId);
                assertThat(result.accountId()).isEqualTo(accountId);
                assertThat(result.merchant()).isEqualTo("SM Supermarket");
                assertThat(result.amount())
                                .isEqualByComparingTo("1250.00");
                assertThat(result.transactionDate())
                                .isEqualTo(transactionDate);
                assertThat(result.category())
                                .isEqualTo("GROCERIES");

                verify(transactionRepository).findById(transactionId);
                verify(transactionAuthorizationService)
                                .authorizeTransactionAccess(
                                                eq(transaction),
                                                eq(authentication));
        }

        @Test
        void shouldThrowWhenTransactionDoesNotExist() {

                UUID transactionId = UUID.randomUUID();

                when(transactionRepository.findById(transactionId))
                                .thenReturn(Optional.empty());

                Authentication authentication = org.mockito.Mockito.mock(Authentication.class);

                assertThatThrownBy(() -> transactionService.getTransaction(transactionId, authentication))
                                .isInstanceOf(TransactionNotFoundException.class)
                                .hasMessage("Transaction not found: " + transactionId);

                verify(transactionRepository).findById(transactionId);
        }


        @Test
        void shouldImportPlaidDebitWithProviderIdAndAvoidDuplicateOnRetry() {
                UUID accountId = UUID.randomUUID();
                String providerId = "plaid-txn-123";
                OffsetDateTime transactionDate = OffsetDateTime.parse("2026-11-09T00:00:00Z");
                PlaidTransactionImportRequest.ImportedTransaction imported =
                                new PlaidTransactionImportRequest.ImportedTransaction(
                                                providerId, accountId, new BigDecimal("45.67"), "USD",
                                                "Coffee shop", "Coffee shop", null, transactionDate, false);
                when(transactionRepository.findByProviderTransactionId(providerId))
                                .thenReturn(Optional.empty());
                when(transactionRepository.save(any(FinancialTransaction.class)))
                                .thenAnswer(invocation -> {
                                        FinancialTransaction transaction = invocation.getArgument(0);
                                        transaction.setId(UUID.randomUUID());
                                        return transaction;
                                });

                var result = transactionService.importPlaidTransactions(
                                new PlaidTransactionImportRequest(List.of(imported), List.of(), List.of()),
                                authentication);

                ArgumentCaptor<FinancialTransaction> captor = ArgumentCaptor.forClass(FinancialTransaction.class);
                verify(transactionRepository).save(captor.capture());
                FinancialTransaction saved = captor.getValue();
                assertThat(result.added()).isEqualTo(1);
                assertThat(result.updated()).isZero();
                assertThat(saved.getProviderTransactionId()).isEqualTo(providerId);
                assertThat(saved.getDirection()).isEqualTo(TransactionDirection.DEBIT);
                assertThat(saved.getAmount()).isEqualByComparingTo("45.67");
                assertThat(saved.getStatus()).isEqualTo(TransactionStatus.COMPLETED);
                verify(transactionAuthorizationService).authorizeAccountAccess(accountId, authentication);
        }

        @Test
        void shouldImportPlaidCreditAsCreditDirection() {
                UUID accountId = UUID.randomUUID();
                String providerId = "plaid-credit-456";
                PlaidTransactionImportRequest.ImportedTransaction imported =
                                new PlaidTransactionImportRequest.ImportedTransaction(
                                                providerId, accountId, new BigDecimal("-125.00"), "USD",
                                                "Payroll deposit", null, null, OffsetDateTime.now(), false);
                when(transactionRepository.findByProviderTransactionId(providerId))
                                .thenReturn(Optional.empty());

                transactionService.importPlaidTransactions(
                                new PlaidTransactionImportRequest(List.of(imported), List.of(), List.of()),
                                authentication);

                ArgumentCaptor<FinancialTransaction> captor = ArgumentCaptor.forClass(FinancialTransaction.class);
                verify(transactionRepository).save(captor.capture());
                assertThat(captor.getValue().getDirection()).isEqualTo(TransactionDirection.CREDIT);
                assertThat(captor.getValue().getAmount()).isEqualByComparingTo("125.00");
        }


        @Test
        void aiContextIncludesOnlyCustomerAccountsAndTheirTransactionsWithCoverageMetadata() {
                UUID ownedAccount = UUID.randomUUID();
                JwtAuthenticationToken authenticatedUser = createAuthentication();
                String token = "Bearer " + authenticatedUser.getToken().getTokenValue();

                when(accountServiceClient.getCustomerAccounts(token))
                                .thenReturn(List.of(new com.ryanbondoc.fintech.transaction.client.CustomerAccountResponse(
                                                ownedAccount, "Checking", "PHP", new BigDecimal("3500.00"), "ACTIVE")));

                FinancialTransaction transaction = FinancialTransaction.builder()
                                .id(UUID.randomUUID())
                                .accountId(ownedAccount)
                                .type(TransactionType.PAYMENT)
                                .direction(TransactionDirection.DEBIT)
                                .amount(new BigDecimal("250.00"))
                                .currency("PHP")
                                .status(TransactionStatus.COMPLETED)
                                .transactionDate(OffsetDateTime.now())
                                .build();

                when(transactionRepository.findByAccountIdInAndTransactionDateGreaterThanEqualOrderByTransactionDateDesc(
                                eq(List.of(ownedAccount)), any(OffsetDateTime.class)))
                                .thenReturn(List.of(transaction));

                var response = transactionService.getFinancialContext(90, 250, authenticatedUser);

                assertThat(response.accounts()).hasSize(1);
                assertThat(response.accounts().get(0).balance()).isEqualByComparingTo("3500.00");
                assertThat(response.transactionCount()).isEqualTo(1);
                assertThat(response.transactions()).hasSize(1);
                assertThat(response.transactions().get(0).accountId()).isEqualTo(ownedAccount);
                assertThat(response.generatedAt()).isNotNull();
                assertThat(response.periodStart()).isNotNull();
                assertThat(response.transactionSource()).isEqualTo("Transaction Service");
                assertThat(response.accountSource()).isEqualTo("Account Service");
                assertThat(response.truncated()).isFalse();
        }

        @Test
        void aiContextMarksLimitedTransactionResultsAsTruncated() {
                UUID account = UUID.randomUUID();
                JwtAuthenticationToken user = createAuthentication();
                String token = "Bearer " + user.getToken().getTokenValue();

                when(accountServiceClient.getCustomerAccounts(token))
                                .thenReturn(List.of(new com.ryanbondoc.fintech.transaction.client.CustomerAccountResponse(
                                                account, "Checking", "USD", BigDecimal.ZERO, "ACTIVE")));
                var transactions = java.util.stream.IntStream.range(0, 3)
                                .mapToObj(i -> FinancialTransaction.builder()
                                                .id(UUID.randomUUID())
                                                .accountId(account)
                                                .type(TransactionType.PAYMENT)
                                                .direction(TransactionDirection.DEBIT)
                                                .amount(BigDecimal.valueOf(i + 1))
                                                .currency("USD")
                                                .status(TransactionStatus.COMPLETED)
                                                .transactionDate(OffsetDateTime.now().minusDays(i))
                                                .build())
                                .toList();
                when(transactionRepository.findByAccountIdInAndTransactionDateGreaterThanEqualOrderByTransactionDateDesc(
                                eq(List.of(account)), any(OffsetDateTime.class))).thenReturn(transactions);

                var result = transactionService.getFinancialContext(90, 2, user);

                assertThat(result.truncated()).isTrue();
                assertThat(result.transactionCount()).isEqualTo(2);
                assertThat(result.transactions()).hasSize(2);
        }

        private JwtAuthenticationToken createAuthentication() {

                Jwt jwt = Jwt.withTokenValue("test-token")
                                .header("alg", "RS256")
                                .claim("sub", UUID.randomUUID().toString())
                                .claim("customerId", UUID.randomUUID().toString())
                                .claim("roles", List.of("USER"))
                                .issuedAt(java.time.Instant.now())
                                .expiresAt(java.time.Instant.now().plusSeconds(3600))
                                .build();

                return new JwtAuthenticationToken(jwt);
        }

        @Test
        void shouldNotQueryTransactionsWhenAccountOwnershipIsDenied() {
                UUID accountId = UUID.randomUUID();

                doThrow(new AccountAccessDeniedException(
                                "Account does not belong to authenticated customer"))
                                .when(transactionAuthorizationService)
                                .authorizeAccountAccess(eq(accountId), eq(authentication));

                assertThatThrownBy(() -> transactionService.getTransactions(accountId, authentication))
                                .isInstanceOf(AccountAccessDeniedException.class);

                verify(transactionAuthorizationService)
                                .authorizeAccountAccess(accountId, authentication);
                verify(transactionRepository, never())
                                .findByAccountIdOrderByTransactionDateDesc(accountId);
        }

        @Test
        void shouldNotSaveTransactionWhenAccountOwnershipIsDenied() {
                UUID accountId = UUID.randomUUID();
                JwtAuthenticationToken authenticatedUser = createAuthentication();
                String bearerToken = "Bearer " + authenticatedUser.getToken().getTokenValue();

                TransactionRequest request = new TransactionRequest(
                                accountId,
                                TransactionType.PAYMENT,
                                TransactionDirection.DEBIT,
                                new BigDecimal("1250.00"),
                                "PHP",
                                "Utility payment",
                                "merchant",
                                "FEES",
                                null);

                when(accountServiceClient.accountExists(eq(accountId), eq(bearerToken)))
                                .thenReturn(true);
                doThrow(new AccountAccessDeniedException(
                                "Account does not belong to authenticated customer"))
                                .when(transactionAuthorizationService)
                                .authorizeAccountAccess(eq(accountId), eq(authenticatedUser));

                assertThatThrownBy(() -> transactionService.createTransaction(request, authenticatedUser))
                                .isInstanceOf(AccountAccessDeniedException.class);

                verify(transactionAuthorizationService)
                                .authorizeAccountAccess(accountId, authenticatedUser);
                verify(transactionRepository, never()).save(any(FinancialTransaction.class));
        }

        @Test
        void shouldNotReturnTransactionWhenAccountOwnershipIsDenied() {
                UUID transactionId = UUID.randomUUID();
                UUID accountId = UUID.randomUUID();
                FinancialTransaction transaction = FinancialTransaction.builder()
                                .id(transactionId)
                                .accountId(accountId)
                                .type(TransactionType.PAYMENT)
                                .direction(TransactionDirection.DEBIT)
                                .amount(new BigDecimal("100.00"))
                                .currency("PHP")
                                .status(TransactionStatus.COMPLETED)
                                .transactionDate(OffsetDateTime.now())
                                .build();
                Authentication authenticatedUser = org.mockito.Mockito.mock(Authentication.class);

                when(transactionRepository.findById(transactionId))
                                .thenReturn(Optional.of(transaction));
                doThrow(new AccountAccessDeniedException(
                                "Transaction does not belong to authenticated customer"))
                                .when(transactionAuthorizationService)
                                .authorizeTransactionAccess(eq(transaction), eq(authenticatedUser));

                assertThatThrownBy(() -> transactionService.getTransaction(transactionId, authenticatedUser))
                                .isInstanceOf(AccountAccessDeniedException.class);

                verify(transactionAuthorizationService)
                                .authorizeTransactionAccess(transaction, authenticatedUser);
        }

        @Test
        void shouldRejectTransactionWhenAccountBelongsToAnotherCustomer() {
                UUID accountId = UUID.randomUUID();

                JwtAuthenticationToken authentication = createAuthentication();

                String bearerToken = "Bearer " + authentication.getToken().getTokenValue();

                TransactionRequest request = new TransactionRequest(
                                accountId,
                                TransactionType.PAYMENT,
                                TransactionDirection.DEBIT,
                                new BigDecimal("1250.00"),
                                "PHP",
                                "Utility payment",
                                "merchant",
                                "FEES",
                                null);

                when(accountServiceClient.accountExists(
                                eq(accountId),
                                eq(bearerToken)))
                                .thenThrow(new AccountAccessDeniedException(
                                                "Account does not belong to authenticated customer"));

                assertThatThrownBy(() -> transactionService.createTransaction(
                                request,
                                authentication))
                                .isInstanceOf(AccountAccessDeniedException.class);

                verify(transactionRepository, never())
                                .save(any(FinancialTransaction.class));
        }


        @Test
        void shouldPreferProviderCategoryWhenImportingPlaidTransaction() {
                UUID accountId = UUID.randomUUID();
                String providerId = "plaid-food-789";
                PlaidTransactionImportRequest.ImportedTransaction imported =
                                new PlaidTransactionImportRequest.ImportedTransaction(
                                                providerId, accountId, new BigDecimal("18.25"), "USD",
                                                "Local merchant", "Local merchant", "FOOD_AND_DRINK",
                                                OffsetDateTime.now(), false);
                when(transactionRepository.findByProviderTransactionId(providerId))
                                .thenReturn(Optional.empty());
                when(transactionRepository.save(any(FinancialTransaction.class)))
                                .thenAnswer(invocation -> invocation.getArgument(0));

                transactionService.importPlaidTransactions(
                                new PlaidTransactionImportRequest(List.of(imported), List.of(), List.of()),
                                authentication);

                ArgumentCaptor<FinancialTransaction> captor = ArgumentCaptor.forClass(FinancialTransaction.class);
                verify(transactionRepository).save(captor.capture());
                assertThat(captor.getValue().getCategory()).isEqualTo("DINING");
        }

        @Test
        void shouldPreserveExistingCategoryWhenPlaidUpdatesTransaction() {
                UUID accountId = UUID.randomUUID();
                String providerId = "plaid-user-corrected-001";
                FinancialTransaction existing = FinancialTransaction.builder()
                                .id(UUID.randomUUID())
                                .accountId(accountId)
                                .type(TransactionType.PAYMENT)
                                .direction(TransactionDirection.DEBIT)
                                .amount(new BigDecimal("30.00"))
                                .currency("USD")
                                .merchant("Old merchant")
                                .description("Old description")
                                .category("Pets")
                                .categoryManuallySet(true)
                                .status(TransactionStatus.COMPLETED)
                                .transactionDate(OffsetDateTime.now())
                                .providerTransactionId(providerId)
                                .build();
                PlaidTransactionImportRequest.ImportedTransaction modified =
                                new PlaidTransactionImportRequest.ImportedTransaction(
                                                providerId, accountId, new BigDecimal("35.00"), "USD",
                                                "New restaurant", "New restaurant", "FOOD_AND_DRINK",
                                                OffsetDateTime.now(), false);
                when(transactionRepository.findByProviderTransactionId(providerId))
                                .thenReturn(Optional.of(existing));
                when(transactionRepository.save(any(FinancialTransaction.class)))
                                .thenAnswer(invocation -> invocation.getArgument(0));

                transactionService.importPlaidTransactions(
                                new PlaidTransactionImportRequest(List.of(), List.of(modified), List.of()),
                                authentication);

                assertThat(existing.getCategory()).isEqualTo("Pets");
                assertThat(existing.getMerchant()).isEqualTo("New restaurant");
                assertThat(existing.getAmount()).isEqualByComparingTo("35.00");
        }
}
