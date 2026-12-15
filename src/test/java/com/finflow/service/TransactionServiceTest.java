package com.finflow.service;

import com.finflow.dto.request.DepositRequest;
import com.finflow.dto.request.TransferRequest;
import com.finflow.dto.request.WithdrawRequest;
import com.finflow.dto.response.TransactionResponse;
import com.finflow.dto.response.TransferReceiptResponse;
import com.finflow.entity.BankAccount;
import com.finflow.entity.Transaction;
import com.finflow.entity.Transfer;
import com.finflow.entity.User;
import com.finflow.enums.AccountStatus;
import com.finflow.enums.AccountType;
import com.finflow.enums.Role;
import com.finflow.enums.TransactionStatus;
import com.finflow.enums.TransactionType;
import com.finflow.enums.TransferStatus;
import com.finflow.exception.BadRequestException;
import com.finflow.exception.DuplicateTransactionException;
import com.finflow.exception.InsufficientBalanceException;
import com.finflow.exception.InvalidAccountStateException;
import com.finflow.repository.BankAccountRepository;
import com.finflow.repository.TransactionRepository;
import com.finflow.repository.TransferRepository;
import com.finflow.security.CustomUserDetails;
import com.finflow.security.SecurityUtils;
import com.finflow.util.ReferenceIdGenerator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TransactionServiceTest {

    @Mock
    private BankAccountRepository bankAccountRepository;
    @Mock
    private TransactionRepository transactionRepository;
    @Mock
    private TransferRepository transferRepository;
    @Mock
    private AccountCacheService accountCacheService;
    @Mock
    private ReferenceIdGenerator referenceIdGenerator;
    @Mock
    private SecurityUtils securityUtils;
    @Mock
    private AuditLogService auditLogService;

    @InjectMocks
    private TransactionService transactionService;

    private User alice;
    private User bob;
    private BankAccount aliceAccount;
    private BankAccount bobAccount;

    @BeforeEach
    void setUp() {
        alice = User.builder().id(1L).username("alice").email("alice@finflow.local").password("pw").fullName("Alice").role(Role.CUSTOMER).enabled(true).build();
        bob = User.builder().id(2L).username("bob").email("bob@finflow.local").password("pw").fullName("Bob").role(Role.CUSTOMER).enabled(true).build();

        aliceAccount = BankAccount.builder()
                .id(10L)
                .accountNumber("40000000000001")
                .user(alice)
                .accountType(AccountType.SAVINGS)
                .status(AccountStatus.ACTIVE)
                .balance(new BigDecimal("1000.0000"))
                .currency("USD")
                .build();

        bobAccount = BankAccount.builder()
                .id(20L)
                .accountNumber("40000000000002")
                .user(bob)
                .accountType(AccountType.CURRENT)
                .status(AccountStatus.ACTIVE)
                .balance(new BigDecimal("250.0000"))
                .currency("USD")
                .build();

        lenient().when(securityUtils.getCurrentUserId()).thenReturn(1L);
        lenient().when(securityUtils.isAdmin()).thenReturn(false);
        lenient().when(securityUtils.getCurrentUser()).thenReturn(new CustomUserDetails(alice));
    }

    @Test
    void deposit_UpdatesBalanceAndEvictsCache() {
        when(bankAccountRepository.findByIdForUpdate(10L)).thenReturn(Optional.of(aliceAccount));
        when(referenceIdGenerator.generateTransactionReference()).thenReturn("TXN-20261215-ABC123");
        when(transactionRepository.save(any(Transaction.class))).thenAnswer(inv -> {
            Transaction tx = inv.getArgument(0);
            tx.setId(100L);
            return tx;
        });

        TransactionResponse response = transactionService.deposit(
                DepositRequest.builder().accountId(10L).amount(new BigDecimal("250.00")).description("Paycheck").build()
        );

        assertThat(response.getBalanceAfter()).isEqualByComparingTo("1250.0000");
        assertThat(response.getType()).isEqualTo(TransactionType.DEPOSIT);
        verify(accountCacheService).evictAccountAndBalance(10L);
    }

    @Test
    void withdraw_InsufficientBalance_ThrowsException() {
        when(bankAccountRepository.findByIdForUpdate(10L)).thenReturn(Optional.of(aliceAccount));

        assertThatThrownBy(() -> transactionService.withdraw(
                WithdrawRequest.builder().accountId(10L).amount(new BigDecimal("1500.00")).build()
        )).isInstanceOf(InsufficientBalanceException.class);

        verify(transactionRepository, never()).save(any());
    }

    @Test
    void transfer_Success_UpdatesBothBalancesAndEvictsBothCaches() {
        TransferRequest request = TransferRequest.builder()
                .fromAccountNumber("40000000000001")
                .toAccountNumber("40000000000002")
                .amount(new BigDecimal("300.00"))
                .idempotencyKey("idem-001")
                .description("Rent")
                .build();

        when(transferRepository.findByIdempotencyKey("idem-001")).thenReturn(Optional.empty());
        when(bankAccountRepository.findByAccountNumberForUpdate("40000000000001")).thenReturn(Optional.of(aliceAccount));
        when(bankAccountRepository.findByAccountNumberForUpdate("40000000000002")).thenReturn(Optional.of(bobAccount));
        when(referenceIdGenerator.generateTransferReference()).thenReturn("TRF-20261215-XYZ999");
        when(referenceIdGenerator.generateTransactionReference()).thenReturn("TXN-1", "TXN-2");
        when(transferRepository.save(any(Transfer.class))).thenAnswer(inv -> {
            Transfer t = inv.getArgument(0);
            t.setId(50L);
            t.setCreatedAt(Instant.now());
            return t;
        });

        TransferReceiptResponse receipt = transactionService.transfer(request);

        assertThat(receipt.getStatus()).isEqualTo(TransferStatus.COMPLETED);
        assertThat(receipt.isIdempotentReplay()).isFalse();
        assertThat(aliceAccount.getBalance()).isEqualByComparingTo("700.0000");
        assertThat(bobAccount.getBalance()).isEqualByComparingTo("550.0000");
        verify(accountCacheService).evictAccountAndBalance(10L);
        verify(accountCacheService).evictAccountAndBalance(20L);
    }

    @Test
    void transfer_SameAccount_ThrowsBadRequest() {
        TransferRequest request = TransferRequest.builder()
                .fromAccountNumber("40000000000001")
                .toAccountNumber("40000000000001")
                .amount(new BigDecimal("50.00"))
                .idempotencyKey("idem-same")
                .build();

        assertThatThrownBy(() -> transactionService.transfer(request))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void transfer_BlockedReceiver_ThrowsInvalidAccountState() {
        bobAccount.setStatus(AccountStatus.BLOCKED);
        TransferRequest request = TransferRequest.builder()
                .fromAccountNumber("40000000000001")
                .toAccountNumber("40000000000002")
                .amount(new BigDecimal("50.00"))
                .idempotencyKey("idem-blocked")
                .build();

        when(transferRepository.findByIdempotencyKey("idem-blocked")).thenReturn(Optional.empty());
        when(bankAccountRepository.findByAccountNumberForUpdate("40000000000001")).thenReturn(Optional.of(aliceAccount));
        when(bankAccountRepository.findByAccountNumberForUpdate("40000000000002")).thenReturn(Optional.of(bobAccount));

        assertThatThrownBy(() -> transactionService.transfer(request))
                .isInstanceOf(InvalidAccountStateException.class);
    }

    @Test
    void transfer_DuplicateIdempotencyKeyDifferentAmount_ThrowsConflict() {
        Transfer existing = Transfer.builder()
                .id(50L)
                .transferReference("TRF-EXISTING")
                .idempotencyKey("idem-dup")
                .fromAccount(aliceAccount)
                .toAccount(bobAccount)
                .amount(new BigDecimal("100.0000"))
                .status(TransferStatus.COMPLETED)
                .build();

        when(transferRepository.findByIdempotencyKey("idem-dup")).thenReturn(Optional.of(existing));

        TransferRequest conflicting = TransferRequest.builder()
                .fromAccountNumber("40000000000001")
                .toAccountNumber("40000000000002")
                .amount(new BigDecimal("200.00"))
                .idempotencyKey("idem-dup")
                .build();

        assertThatThrownBy(() -> transactionService.transfer(conflicting))
                .isInstanceOf(DuplicateTransactionException.class);
    }
}
