package com.finflow.service;

import com.finflow.dto.request.CreateAccountRequest;
import com.finflow.dto.response.AccountResponse;
import com.finflow.dto.response.BalanceResponse;
import com.finflow.entity.BankAccount;
import com.finflow.entity.User;
import com.finflow.enums.AccountStatus;
import com.finflow.exception.ResourceNotFoundException;
import com.finflow.exception.UnauthorizedAccountAccessException;
import com.finflow.repository.BankAccountRepository;
import com.finflow.repository.UserRepository;
import com.finflow.security.SecurityUtils;
import com.finflow.util.AccountNumberGenerator;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Locale;

@Service
@RequiredArgsConstructor
public class AccountService {

    private final BankAccountRepository bankAccountRepository;
    private final UserRepository userRepository;
    private final AccountNumberGenerator accountNumberGenerator;
    private final AccountCacheService accountCacheService;
    private final SecurityUtils securityUtils;
    private final AuditLogService auditLogService;

    @Transactional
    public AccountResponse createAccount(CreateAccountRequest request) {
        Long userId = securityUtils.getCurrentUserId();
        User owner = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        String accountNumber = generateUniqueAccountNumber();
        String currency = (request.getCurrency() == null || request.getCurrency().isBlank())
                ? "USD"
                : request.getCurrency().trim().toUpperCase(Locale.ROOT);

        BankAccount account = BankAccount.builder()
                .accountNumber(accountNumber)
                .user(owner)
                .accountType(request.getAccountType())
                .status(AccountStatus.ACTIVE)
                .balance(BigDecimal.ZERO)
                .currency(currency)
                .build();

        BankAccount saved = bankAccountRepository.save(account);
        AccountResponse response = toAccountResponse(saved);
        accountCacheService.putAccount(response);

        auditLogService.logFinancialEvent(
                "ACCOUNT_CREATED",
                owner.getUsername(),
                saved.getAccountNumber(),
                saved.getAccountNumber(),
                BigDecimal.ZERO,
                "SUCCESS"
        );
        return response;
    }

    @Transactional(readOnly = true)
    public List<AccountResponse> getMyAccounts() {
        Long userId = securityUtils.getCurrentUserId();
        return bankAccountRepository.findByUserIdOrderByCreatedAtDesc(userId)
                .stream()
                .map(this::toAccountResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public AccountResponse getAccountById(Long accountId) {
        Long currentUserId = securityUtils.getCurrentUserId();
        boolean admin = securityUtils.isAdmin();

        AccountResponse cached = accountCacheService.getAccount(accountId).orElse(null);
        if (cached != null) {
            enforceOwnership(cached.getOwnerId(), currentUserId, admin);
            return cached;
        }

        BankAccount account = bankAccountRepository.findById(accountId)
                .orElseThrow(() -> new ResourceNotFoundException("Bank account not found with id: " + accountId));
        enforceOwnership(account.getUser().getId(), currentUserId, admin);

        AccountResponse response = toAccountResponse(account);
        accountCacheService.putAccount(response);
        return response;
    }

    @Transactional(readOnly = true)
    public BalanceResponse getAccountBalance(Long accountId) {
        Long currentUserId = securityUtils.getCurrentUserId();
        boolean admin = securityUtils.isAdmin();

        BalanceResponse cached = accountCacheService.getBalance(accountId).orElse(null);
        if (cached != null) {
            // Verify ownership via account lookup/cache
            AccountResponse account = getAccountById(accountId);
            enforceOwnership(account.getOwnerId(), currentUserId, admin);
            return cached;
        }

        BankAccount account = bankAccountRepository.findById(accountId)
                .orElseThrow(() -> new ResourceNotFoundException("Bank account not found with id: " + accountId));
        enforceOwnership(account.getUser().getId(), currentUserId, admin);

        BalanceResponse response = BalanceResponse.builder()
                .accountId(account.getId())
                .accountNumber(account.getAccountNumber())
                .balance(account.getBalance())
                .currency(account.getCurrency())
                .status(account.getStatus())
                .retrievedAt(Instant.now())
                .build();
        accountCacheService.putBalance(response);
        return response;
    }

    public AccountResponse toAccountResponse(BankAccount account) {
        return AccountResponse.builder()
                .id(account.getId())
                .accountNumber(account.getAccountNumber())
                .ownerId(account.getUser().getId())
                .ownerUsername(account.getUser().getUsername())
                .accountType(account.getAccountType())
                .status(account.getStatus())
                .balance(account.getBalance())
                .currency(account.getCurrency())
                .createdAt(account.getCreatedAt())
                .updatedAt(account.getUpdatedAt())
                .build();
    }

    private void enforceOwnership(Long ownerId, Long currentUserId, boolean isAdmin) {
        if (!isAdmin && !ownerId.equals(currentUserId)) {
            throw new UnauthorizedAccountAccessException("You are not authorized to access this bank account");
        }
    }

    private String generateUniqueAccountNumber() {
        for (int attempt = 0; attempt < 10; attempt++) {
            String candidate = accountNumberGenerator.generate();
            if (!bankAccountRepository.existsByAccountNumber(candidate)) {
                return candidate;
            }
        }
        throw new IllegalStateException("Failed to generate a unique bank account number");
    }
}
