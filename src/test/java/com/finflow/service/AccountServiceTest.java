package com.finflow.service;

import com.finflow.dto.request.CreateAccountRequest;
import com.finflow.dto.response.AccountResponse;
import com.finflow.dto.response.BalanceResponse;
import com.finflow.entity.BankAccount;
import com.finflow.entity.User;
import com.finflow.enums.AccountStatus;
import com.finflow.enums.AccountType;
import com.finflow.enums.Role;
import com.finflow.exception.UnauthorizedAccountAccessException;
import com.finflow.repository.BankAccountRepository;
import com.finflow.repository.UserRepository;
import com.finflow.security.SecurityUtils;
import com.finflow.util.AccountNumberGenerator;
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
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AccountServiceTest {

    @Mock
    private BankAccountRepository bankAccountRepository;
    @Mock
    private UserRepository userRepository;
    @Mock
    private AccountNumberGenerator accountNumberGenerator;
    @Mock
    private AccountCacheService accountCacheService;
    @Mock
    private SecurityUtils securityUtils;
    @Mock
    private AuditLogService auditLogService;

    @InjectMocks
    private AccountService accountService;

    private User owner;
    private BankAccount account;

    @BeforeEach
    void setUp() {
        owner = User.builder()
                .id(1L)
                .username("alice")
                .email("alice@finflow.local")
                .password("encoded")
                .fullName("Alice")
                .role(Role.CUSTOMER)
                .build();

        account = BankAccount.builder()
                .id(100L)
                .accountNumber("40123456789012")
                .user(owner)
                .accountType(AccountType.SAVINGS)
                .status(AccountStatus.ACTIVE)
                .balance(new BigDecimal("500.0000"))
                .currency("USD")
                .build();
    }

    @Test
    void createAccount_GeneratesUniqueNumberAndCaches() {
        when(securityUtils.getCurrentUserId()).thenReturn(1L);
        when(userRepository.findById(1L)).thenReturn(Optional.of(owner));
        when(accountNumberGenerator.generate()).thenReturn("40123456789012");
        when(bankAccountRepository.existsByAccountNumber("40123456789012")).thenReturn(false);
        when(bankAccountRepository.save(any(BankAccount.class))).thenReturn(account);

        AccountResponse response = accountService.createAccount(
                CreateAccountRequest.builder().accountType(AccountType.SAVINGS).currency("usd").build()
        );

        assertThat(response.getAccountNumber()).isEqualTo("40123456789012");
        assertThat(response.getStatus()).isEqualTo(AccountStatus.ACTIVE);
        verify(accountCacheService).putAccount(any(AccountResponse.class));
    }

    @Test
    void getAccountById_UnauthorizedUser_ThrowsForbidden() {
        when(securityUtils.getCurrentUserId()).thenReturn(999L);
        when(securityUtils.isAdmin()).thenReturn(false);
        when(accountCacheService.getAccount(100L)).thenReturn(Optional.empty());
        when(bankAccountRepository.findById(100L)).thenReturn(Optional.of(account));

        assertThatThrownBy(() -> accountService.getAccountById(100L))
                .isInstanceOf(UnauthorizedAccountAccessException.class);
    }

    @Test
    void getAccountBalance_CacheHit_DoesNotQueryRepositoryForBalance() {
        BalanceResponse cachedBalance = BalanceResponse.builder()
                .accountId(100L)
                .accountNumber("40123456789012")
                .balance(new BigDecimal("500.0000"))
                .currency("USD")
                .status(AccountStatus.ACTIVE)
                .retrievedAt(Instant.now())
                .build();

        AccountResponse cachedAccount = AccountResponse.builder()
                .id(100L)
                .ownerId(1L)
                .accountNumber("40123456789012")
                .build();

        when(securityUtils.getCurrentUserId()).thenReturn(1L);
        when(securityUtils.isAdmin()).thenReturn(false);
        when(accountCacheService.getBalance(100L)).thenReturn(Optional.of(cachedBalance));
        when(accountCacheService.getAccount(100L)).thenReturn(Optional.of(cachedAccount));

        BalanceResponse result = accountService.getAccountBalance(100L);

        assertThat(result.getBalance()).isEqualByComparingTo("500.0000");
        verify(bankAccountRepository, never()).findById(any());
    }
}
